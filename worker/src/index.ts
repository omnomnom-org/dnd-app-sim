import { DurableObject } from "cloudflare:workers";
import { Hono } from "hono";
import {
	containerKeys,
	FIGHT_PATH,
	INSTANCE_NAME,
	pageKey,
	problem,
	startFingerprint,
} from "./party-page";
import { TimedOut, within } from "./within";

export { PartyPage } from "./party-page";

const PORT = 8080;
// JVM cold starts are slow, so keep an idle container warm well past a typical polling gap.
const INACTIVITY_TIMEOUT_MS = 20 * 60 * 1000;
// Spring Boot plus the seed catalog takes seconds to start; allow up to about two minutes.
const READINESS_ATTEMPTS = 120;
const INSTANCE = "standard-4";
// How many of the party page's fights may run at once, over all visitors. The rest of the executor stays for the owner.
const PAGE_FIGHTS = 2;
// Under this name since it was made of the keys alone.
const START_FINGERPRINT = "keys-fingerprint";
// How long the container has for the party page's answer, from handing it the request. A fight's place is given back
// then, however long the fight goes on.
const PAGE_FIGHT_LIMIT_MS = 150_000;
const PAGE_LIST_LIMIT_MS = 30_000;
// How long a restart waits for the old container to stop. Every request waits behind it, the owner's too.
const STOP_LIMIT_MS = 30_000;

export class SimContainer extends DurableObject<Env> {
	private starting: Promise<void> | undefined;
	private monitoring: Promise<void> | undefined;
	private pageFights = 0;

	constructor(ctx: DurableObjectState, env: Env) {
		super(ctx, env);
		const container = ctx.container;
		if (container?.running) {
			// Restore the timeout and exit monitoring after a DO restart.
			void ctx.blockConcurrencyWhile(() =>
				container.setInactivityTimeout(INACTIVITY_TIMEOUT_MS),
			);
			this.observeExit();
		}
	}

	async fetch(request: Request): Promise<Response> {
		try {
			await this.ready();
		} catch (error) {
			if (!(error instanceof TimedOut)) throw error;
			console.error("Container did not stop for its restart, status 503");
			return problem("restarting");
		}

		const url = new URL(request.url);
		url.protocol = "http:";
		url.host = "container";
		const forwarded = new Request(url, request);
		forwarded.headers.delete("host");
		return this.ctx.container!.getTcpPort(PORT).fetch(forwarded);
	}

	/**
	 * A fight for the party page. Its slot is counted here, where there is one count for everybody, and is given back when
	 * the container has answered or failed, or its time is up: not when the caller goes away, because the fight runs on.
	 */
	async pageFight(body: ArrayBuffer): Promise<Response> {
		if (this.pageFights >= PAGE_FIGHTS) return problem("busy");
		this.pageFights++;
		try {
			return await this.pageRequest(FIGHT_PATH, body);
		} finally {
			this.pageFights--;
		}
	}

	/** A content list for the party page. */
	pageList(path: string): Promise<Response> {
		return this.pageRequest(path);
	}

	// Never throws, and logs no error object: what goes wrong here is answered with a fixed text.
	private async pageRequest(path: string, body?: ArrayBuffer): Promise<Response> {
		try {
			const key = await pageKey(this.env.SIM_API_KEYS);
			if (!key) return problem("closed");
			try {
				await this.ready();
			} catch (error) {
				console.error("party-page: container did not start, status 503");
				return problem(error instanceof TimedOut ? "restarting" : "unavailable");
			}
			const headers = new Headers({ "X-API-Key": key });
			if (body) headers.set("Content-Type", "application/json");
			const method = body ? "POST" : "GET";
			const limit = body ? PAGE_FIGHT_LIMIT_MS : PAGE_LIST_LIMIT_MS;
			const { response, answer } = await within(limit, async (signal) => {
				const request = new Request(`http://container${path}`, { method, headers, body, signal });
				const response = await this.ctx.container!.getTcpPort(PORT).fetch(request);
				// Read to the end: the slot stays taken until the whole answer is here.
				return { response, answer: await response.arrayBuffer() };
			});
			// The container was started without today's key.
			if (response.status === 401) return problem("restarting");
			const passed = new Headers();
			for (const name of ["Content-Type", "Retry-After"]) {
				const value = response.headers.get(name);
				if (value) passed.set(name, value);
			}
			return new Response(answer.byteLength ? answer : null, { status: response.status, headers: passed });
		} catch {
			console.error("party-page: container request failed, status 502");
			return problem("failed");
		}
	}

	// Share startup across concurrent requests, including after a failed attempt.
	private ready(): Promise<void> {
		this.starting ??= this.startAndWaitForPort().finally(() => {
			this.starting = undefined;
		});
		return this.starting;
	}

	private async startAndWaitForPort(): Promise<void> {
		const container = this.ctx.container!;
		const keys = await containerKeys(this.env.SIM_API_KEYS);
		const image = container.images.base;
		const fingerprint = await startFingerprint(keys, image);
		// The container takes its keys and its image at its start only: after a rotation the old keys would go on working,
		// and after a deploy the old program would go on answering for as long as somebody asks it something.
		if (container.running && (await this.ctx.storage.get(START_FINGERPRINT)) !== fingerprint) {
			await this.stop(container);
		}
		if (!container.running) {
			// Stored first: a write that fails after the start would have every later request restart the new container.
			await this.ctx.storage.put(START_FINGERPRINT, fingerprint);
			container.start({
				image,
				instance: INSTANCE,
				// The D1 report store calls the Cloudflare API over the internet.
				enableInternet: true,
				env: {
					SERVER_PORT: String(PORT),
					CF_ACCOUNT_ID: this.env.CF_ACCOUNT_ID,
					CF_D1_DATABASE_ID: this.env.CF_D1_DATABASE_ID,
					CF_API_TOKEN: this.env.CF_API_TOKEN,
					SIM_API_KEYS: keys,
				},
			});
		}
		this.observeExit();
		await container.setInactivityTimeout(INACTIVITY_TIMEOUT_MS);

		// running means startup was requested, not that the HTTP server is ready.
		const port = container.getTcpPort(PORT);
		for (let attempt = 0; attempt < READINESS_ATTEMPTS; attempt++) {
			try {
				const response = await port.fetch("http://container/actuator/health", {
					signal: AbortSignal.timeout(1000),
				});
				await response.body?.cancel();
				if (response.ok) return;
			} catch {
				// The port may not be listening yet. Retry the readiness probe only.
			}
			await scheduler.wait(500);
		}
		throw new Error(`Container did not become ready on port ${PORT}`);
	}

	// Gives up with a TimedOut when the container still runs at the end of the wait.
	private async stop(container: Container): Promise<void> {
		this.observeExit();
		try {
			// Until the old container's exit is seen, the new one would not be observed.
			await within(STOP_LIMIT_MS, () => Promise.all([container.destroy(), this.monitoring]));
		} catch (error) {
			if (!(error instanceof TimedOut) || container.running) throw error;
			// It has stopped and only the report of its exit is missing.
			this.monitoring = undefined;
		}
	}

	private observeExit(): void {
		if (this.monitoring) return;
		const watched: Promise<void> = this.ctx
			.container!.monitor()
			.then(() => console.log("Container exited successfully"))
			.catch((error: unknown) => console.error("Container failed:", error))
			.finally(() => {
				if (this.monitoring === watched) this.monitoring = undefined;
			});
		this.monitoring = watched;
		this.ctx.waitUntil(watched);
	}
}

const app = new Hono<{ Bindings: Env }>();

const toContainer = (env: Env, request: Request) =>
	env.SIM_CONTAINER.getByName(INSTANCE_NAME).fetch(request);

app.all("/api/v1/*", (c) => toContainer(c.env, c.req.raw));
app.get("/actuator/health", (c) => toContainer(c.env, c.req.raw));

app.onError((error, c) => {
	console.error("Container request failed:", error);
	return c.text(
		"Container request failed. Check the Worker logs and retry.",
		502,
	);
});

export default app;
