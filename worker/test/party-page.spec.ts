import { createHmac } from "node:crypto";
import { createExecutionContext, runInDurableObject } from "cloudflare:test";
import { env as runtimeEnv } from "cloudflare:workers";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import productionConfig from "../wrangler.jsonc?raw";
import worker, { PartyPage } from "../src/index";
import { pageKey, startFingerprint } from "../src/party-page";
import { createContainer } from "./fake-container";

// HMAC-SHA256 of "party-page" with the made-up keys.
const KEY_OF_KEY_1 = createHmac("sha256", "key-1").update("party-page").digest("hex");
const KEY_OF_KEY_2 = createHmac("sha256", "key-2").update("party-page").digest("hex");
// Made-up visitor hashes, in the one form that is taken.
const visitorKey = (digit: string) => digit.repeat(64);
const VISITOR = visitorKey("1");
const [VISITOR_A, VISITOR_B, VISITOR_C, VISITOR_D] = ["a", "b", "c", "d"].map(visitorKey);
const BODY_LIMIT = 65_536;
const FIGHT = "/api/v1/simulate/encounter";
const MONSTERS = "/api/v1/content/monsters";

const logged: string[] = [];

beforeEach(() => {
	logged.length = 0;
	for (const level of ["log", "info", "warn", "error", "debug"] as const) {
		vi.spyOn(console, level).mockImplementation((...args: unknown[]) => {
			logged.push(args.map((arg) => (arg instanceof Error ? `${arg.message} ${arg.stack}` : String(arg))).join(" "));
		});
	}
});
afterEach(() => {
	vi.useRealTimers();
	vi.restoreAllMocks();
});

type Options = { keys?: string; partyPage?: string; running?: boolean; storage?: Map<string, unknown> };

function createPage({ keys = "key-1,key-2", partyPage = "on", running = false, storage }: Options = {}) {
	const sim = createContainer(running, keys, storage);
	const runs = vi.fn(async (_options: { key: string }) => ({ success: true }));
	const reads = vi.fn(async (_options: { key: string }) => ({ success: true }));
	const getByName = vi.fn((_name: string) => sim.object);
	const env = {
		PARTY_PAGE: partyPage,
		PAGE_RUNS: { limit: runs },
		PAGE_READS: { limit: reads },
		SIM_CONTAINER: { getByName },
		SIM_API_KEYS: keys,
	} as unknown as Env;
	const page = new PartyPage(createExecutionContext(), env);
	return { ...sim, env, page, runs, reads, getByName };
}

const request = (path: string, init: RequestInit = {}) =>
	new Request(`https://simulator${path}`, { headers: { "X-Visitor-Key": VISITOR }, ...init });

const fight = (body = "{}", visitor = VISITOR, signal?: AbortSignal) =>
	request(FIGHT, { method: "POST", body, signal, headers: { "X-Visitor-Key": visitor } });

async function expectProblem(response: Response, status: number, code: string, retryAfter: string | null = null) {
	expect(response.status).toBe(status);
	expect(response.headers.get("Content-Type")).toBe("application/problem+json");
	expect(response.headers.get("Retry-After")).toBe(retryAfter);
	const body = await response.text();
	expect(JSON.parse(body)).toMatchObject({ status, code, type: `urn:dnd-app-sim:problem:${code}` });
	return body;
}

// Holds every forwarded request back until the test answers it.
function holdAnswers(forward: ReturnType<typeof createContainer>["forward"]) {
	const waiting: { resolve: (response: Response) => void; reject: (error: Error) => void }[] = [];
	forward.mockImplementation(
		() =>
			new Promise<Response>((resolve, reject) => {
				waiting.push({ resolve, reject });
			}),
	);
	return waiting;
}

const forwarded = (forward: ReturnType<typeof createContainer>["forward"]) =>
	forward.mock.calls.map(([sent]) => {
		const url = new URL(sent.url);
		return `${sent.method} ${url.pathname}${url.search}`;
	});

describe("the switch PARTY_PAGE", () => {
	it.each([undefined, "", "off", "ON", "true", "on "])("is closed when it is %j", async (partyPage) => {
		const { env, page, getByName, runs, reads, container } = createPage();
		(env as { PARTY_PAGE: unknown }).PARTY_PAGE = partyPage;
		for (const sent of [fight(), request(MONSTERS), request("/anything")]) {
			await expectProblem(await page.fetch(sent), 503, "closed");
		}
		expect(getByName).not.toHaveBeenCalled();
		expect(container.start).not.toHaveBeenCalled();
		expect(runs).not.toHaveBeenCalled();
		expect(reads).not.toHaveBeenCalled();
	});
});

describe("paths and methods", () => {
	it("offers a binding nothing but fetch", () => {
		expect(Object.getOwnPropertyNames(PartyPage.prototype)).toEqual(["constructor", "fetch"]);
	});

	it("lets the fight and the seven lists through, to the one instance", async () => {
		const { page, forward, getByName } = createPage();
		for (const sent of [
			fight(),
			request(`${MONSTERS}?q=gob&limit=5`),
			request("/api/v1/content/weapons?level=5"),
			request("/api/v1/content/armors?level=5"),
			request("/api/v1/content/spells?class=wizard&level=5"),
			request("/api/v1/content/feats?class=wizard&level=5"),
			request("/api/v1/content/items?class=wizard&level=5&q=belt"),
			request("/api/v1/content/species?class=wizard&level=5"),
		]) {
			expect((await page.fetch(sent)).status).toBe(200);
		}
		expect(forwarded(forward)).toEqual([
			`POST ${FIGHT}`,
			`GET ${MONSTERS}?q=gob&limit=5`,
			"GET /api/v1/content/weapons?level=5",
			"GET /api/v1/content/armors?level=5",
			"GET /api/v1/content/spells?class=wizard&level=5",
			"GET /api/v1/content/feats?class=wizard&level=5",
			"GET /api/v1/content/items?class=wizard&level=5&q=belt",
			"GET /api/v1/content/species?class=wizard&level=5",
		]);
		expect(getByName.mock.calls).toEqual(Array(8).fill(["sim"]));
	});

	it.each([
		["GET", FIGHT],
		["PUT", FIGHT],
		["OPTIONS", FIGHT],
		["POST", `${FIGHT}/`],
		["POST", "/api/v1/simulate/eval"],
		["POST", "/api/v1/simulate/campaign"],
		["POST", "/api/v1/simulate/optimize"],
		["POST", MONSTERS],
		["HEAD", MONSTERS],
		["DELETE", "/api/v1/jobs/j1"],
		["GET", "/api/v1/reports/abc12345"],
		["GET", "/api/v1/content/classes"],
		["GET", "/api/v1/content/Monsters"],
		["GET", "/api/v1/content/feats/x"],
		["GET", "/api/v1/content/items/x"],
		["GET", "/api/v1/content/species/x"],
		["GET", `${MONSTERS}/`],
		["GET", `${MONSTERS};x=1`],
		["GET", "/actuator/health"],
		["GET", "//api/v1/content/monsters"],
		["GET", "/api/v1/content/%6donsters"],
		["GET", "/api/v1/content/../reports"],
		["GET", "/api/v1/content/%2e%2e/reports"],
		["GET", `${MONSTERS}/%2E%2E/%2E%2E/reports`],
		["GET", "/api/v1/content/..%2freports"],
		["GET", "/api/v1/content/%2e%2e%2freports"],
		["GET", `${MONSTERS}%2f..%2f..%2freports`],
		["GET", "/api/v1/content/monsters\\..\\..\\reports"],
	])("answers 404 to %s %s without touching the container", async (method, path) => {
		const { page, getByName, runs, reads } = createPage();
		const response = await page.fetch(request(path, { method }));
		await expectProblem(response, 404, "not-found");
		expect(getByName).not.toHaveBeenCalled();
		expect(runs).not.toHaveBeenCalled();
		expect(reads).not.toHaveBeenCalled();
	});

	it("sends on the path it checked, not the one that was written", async () => {
		const { page, forward } = createPage();
		await page.fetch(request("/api/v1/reports/%2e%2e/content/monsters"));
		expect(forwarded(forward)).toEqual([`GET ${MONSTERS}`]);
	});

	it("drops a fight's query", async () => {
		const { page, forward } = createPage();
		await page.fetch(request(`${FIGHT}?logRun=1`, { method: "POST", body: "{}" }));
		expect(forwarded(forward)).toEqual([`POST ${FIGHT}`]);
	});
});

describe("keys and headers", () => {
	const callers = {
		Authorization: "Bearer key-1",
		"X-API-Key": "key-1",
		"X-Visitor": "203.0.113.7",
		"X-Visitor-Key": VISITOR,
		"X-HTTP-Method-Override": "DELETE",
		"Content-Type": "text/plain",
		Cookie: "a=b",
	};

	it("throws the caller's headers away and sends its own key", async () => {
		const { page, forward } = createPage();
		await page.fetch(request(FIGHT, { method: "POST", body: '{"seed":1}', headers: callers }));
		await page.fetch(request(MONSTERS, { headers: callers }));
		const [[posted], [listed]] = forward.mock.calls;
		expect(Object.fromEntries(posted.headers)).toEqual({
			"content-type": "application/json",
			"x-api-key": KEY_OF_KEY_1,
		});
		expect(Object.fromEntries(listed.headers)).toEqual({ "x-api-key": KEY_OF_KEY_1 });
		expect(await posted.text()).toBe('{"seed":1}');
	});

	it("sends the key the container was started with, which is none of the owner's", async () => {
		const { page, forward, container } = createPage();
		await page.fetch(fight());
		const [{ env }] = container.start.mock.calls[0];
		const sent = forward.mock.calls[0][0].headers.get("X-API-Key");
		expect(env.SIM_API_KEYS).toBe(`key-1,key-2,${KEY_OF_KEY_1}`);
		expect(env.SIM_API_KEYS.split(",").at(-1)).toBe(sent);
		expect(["key-1", "key-2"]).not.toContain(sent);
	});

	it.each([
		[" key-1 ,, key-2 ,", KEY_OF_KEY_1],
		[" , key-2", KEY_OF_KEY_2],
		["key-1\n", KEY_OF_KEY_1],
	])("derives from the first entry that is not blank in %j", async (keys, derived) => {
		const { page, forward, container } = createPage({ keys });
		await page.fetch(fight());
		expect(forward.mock.calls[0][0].headers.get("X-API-Key")).toBe(derived);
		expect(container.start.mock.calls[0][0].env.SIM_API_KEYS).toBe(`${keys},${derived}`);
	});

	it.each(["", " ", ",", " , ,"])("derives nothing and stays shut when the keys are %j", async (keys) => {
		expect(await pageKey(keys)).toBeUndefined();
		const { page, forward, container, object } = createPage({ keys });
		await expectProblem(await page.fetch(fight()), 503, "closed");
		await expectProblem(await page.fetch(request(MONSTERS)), 503, "closed");
		expect(container.start).not.toHaveBeenCalled();
		expect(forward).not.toHaveBeenCalled();
		// The default export still starts the container, with nothing added.
		await object.fetch(new Request("https://example.com/actuator/health"));
		expect(container.start.mock.calls[0][0].env.SIM_API_KEYS).toBe(keys);
	});

	it("puts the key into no log and no answer, whatever fails", async () => {
		vi.spyOn(scheduler, "wait").mockResolvedValue(undefined);
		const answers: string[] = [];
		const leak = new Error(`refused ${KEY_OF_KEY_1} key-1`);
		const failing = createPage();
		failing.forward.mockRejectedValueOnce(leak);
		failing.forward.mockResolvedValueOnce(new Response(KEY_OF_KEY_1, { status: 401 }));
		const unstartable = createPage();
		unstartable.container.start.mockImplementation(() => {
			throw leak;
		});
		const unreachable = createPage();
		unreachable.runs.mockRejectedValue(leak);
		const limited = createPage();
		limited.runs.mockResolvedValue({ success: false });
		const restarted = createPage({ running: true });
		const body = '{"party":"made-up-body-text"}';
		for (const { page } of [failing, failing, unstartable, unreachable, limited, restarted]) {
			const response = await page.fetch(fight(body));
			answers.push(`${response.status} ${JSON.stringify([...response.headers])} ${await response.text()}`);
		}
		expect(restarted.container.destroy).toHaveBeenCalledOnce();
		expect(answers.map((answer) => answer.slice(0, 3))).toEqual(["502", "503", "503", "502", "429", "200"]);
		expect(logged).not.toHaveLength(0);
		for (const text of [...answers, ...logged]) {
			expect(text).not.toContain(KEY_OF_KEY_1);
			expect(text).not.toContain("key-1");
			expect(text).not.toContain("made-up-body-text");
			expect(text).not.toContain(VISITOR);
		}
	});
});

describe("the visitor", () => {
	it.each([
		{},
		{ "X-Visitor-Key": "" },
		{ "X-Visitor-Key": "  " },
		{ "X-Visitor": VISITOR },
		{ "X-Visitor-Key": "203.0.113.7" },
		{ "X-Visitor-Key": "a".repeat(63) },
		{ "X-Visitor-Key": "a".repeat(65) },
		{ "X-Visitor-Key": "A".repeat(64) },
		{ "X-Visitor-Key": "g".repeat(64) },
		{ "X-Visitor-Key": `${"a".repeat(64)}, ${"b".repeat(64)}` },
	] as HeadersInit[])(
		"answers 400 without a visitor key of 64 lower-case hex characters: %j",
		async (headers) => {
			const { page, getByName, runs, reads } = createPage();
			await expectProblem(await page.fetch(request(FIGHT, { method: "POST", body: "{}", headers })), 400, "bad-request");
			await expectProblem(await page.fetch(request(MONSTERS, { headers })), 400, "bad-request");
			expect(getByName).not.toHaveBeenCalled();
			expect(runs).not.toHaveBeenCalled();
			expect(reads).not.toHaveBeenCalled();
		},
	);

	it("takes every hex character", async () => {
		const { page } = createPage();
		const all = "0123456789abcdef".repeat(4);
		expect((await page.fetch(fight("{}", all))).status).toBe(200);
	});

	it.each(["PAGE_RUNS", "PAGE_READS"] as const)("stays shut when the limit %s is not bound", async (binding) => {
		const { env, page, getByName } = createPage();
		delete (env as Partial<Env>)[binding];
		const sent = binding === "PAGE_RUNS" ? fight() : request(MONSTERS);
		await expectProblem(await page.fetch(sent), 502, "failed");
		expect(getByName).not.toHaveBeenCalled();
	});

	it("counts fights and list reads apart, by the visitor key", async () => {
		const { page, runs, reads } = createPage();
		await page.fetch(fight());
		expect(runs.mock.calls).toEqual([[{ key: VISITOR }]]);
		expect(reads).not.toHaveBeenCalled();
		await page.fetch(request(MONSTERS));
		expect(reads.mock.calls).toEqual([[{ key: VISITOR }]]);
		expect(runs).toHaveBeenCalledOnce();
	});

	it("answers 429 over the limit, without the container", async () => {
		const { page, runs, reads, getByName } = createPage();
		runs.mockResolvedValue({ success: false });
		reads.mockResolvedValue({ success: false });
		await expectProblem(await page.fetch(fight()), 429, "rate-limited", "60");
		await expectProblem(await page.fetch(request(MONSTERS)), 429, "rate-limited", "60");
		expect(getByName).not.toHaveBeenCalled();
	});
});

describe("the two slots", () => {
	async function twoRunning(options: Options = {}) {
		const sim = createPage(options);
		const waiting = holdAnswers(sim.forward);
		const running = [sim.page.fetch(fight("{}", VISITOR_A)), sim.page.fetch(fight("{}", VISITOR_B))];
		await vi.waitFor(() => expect(waiting).toHaveLength(2));
		return { ...sim, waiting, running };
	}

	it("turns the third fight away, whoever asks and through whichever isolate", async () => {
		const { env, forward, waiting, running } = await twoRunning();
		const elsewhere = new PartyPage(createExecutionContext(), env);
		await expectProblem(await elsewhere.fetch(fight("{}", VISITOR_C)), 429, "busy", "5");
		expect(forward).toHaveBeenCalledTimes(2);
		waiting.forEach(({ resolve }) => resolve(new Response("done")));
		expect(await Promise.all(running.map(async (answer) => (await answer).text()))).toEqual(["done", "done"]);
	});

	it("frees a slot when its fight is answered", async () => {
		const { page, waiting, running } = await twoRunning();
		waiting[0].resolve(new Response("done"));
		await running[0];
		const third = page.fetch(fight("{}", VISITOR_C));
		await vi.waitFor(() => expect(waiting).toHaveLength(3));
		await expectProblem(await page.fetch(fight("{}", VISITOR_D)), 429, "busy", "5");
		waiting[1].resolve(new Response("done"));
		waiting[2].resolve(new Response("done"));
		expect((await third).status).toBe(200);
	});

	it("counts a slot before anything is waited for", async () => {
		const { object, forward } = createPage();
		const waiting = holdAnswers(forward);
		const fights = [1, 2, 3, 4, 5].map(() => object.pageFight(new ArrayBuffer(2)));
		await vi.waitFor(() => expect(waiting).toHaveLength(2));
		await scheduler.wait(20);
		expect(forward).toHaveBeenCalledTimes(2);
		waiting.forEach(({ resolve }) => resolve(new Response("done")));
		const statuses = (await Promise.all(fights)).map((answer) => answer.status);
		expect(statuses).toEqual([200, 200, 429, 429, 429]);
	});

	it("starts a sleeping container for a fight and sets how long it stays awake", async () => {
		const { page, container } = createPage();
		await page.fetch(fight());
		expect(container.setInactivityTimeout).toHaveBeenCalledWith(20 * 60 * 1000);
	});

	it("does not count list reads", async () => {
		const { page, waiting } = await twoRunning();
		const list = page.fetch(request(MONSTERS));
		await vi.waitFor(() => expect(waiting).toHaveLength(3));
		waiting.forEach(({ resolve }) => resolve(new Response("done")));
		expect((await list).status).toBe(200);
	});

	it("keeps the slot until the container answers, when the visitor has hung up", async () => {
		const { page, forward } = createPage();
		const waiting = holdAnswers(forward);
		const visitors = [new AbortController(), new AbortController()];
		const running = visitors.map((visitor) => page.fetch(fight("{}", VISITOR, visitor.signal)));
		await vi.waitFor(() => expect(waiting).toHaveLength(2));
		visitors.forEach((visitor) => visitor.abort());
		await scheduler.wait(20);
		// The fight goes on in the container, and nothing told it to stop.
		expect(forward.mock.calls.map(([sent]) => sent.signal.aborted)).toEqual([false, false]);
		await expectProblem(await page.fetch(fight("{}", VISITOR_C)), 429, "busy", "5");
		waiting.forEach(({ resolve }) => resolve(new Response("done")));
		await Promise.all(running);
		const next = page.fetch(fight("{}", VISITOR_C));
		await vi.waitFor(() => expect(waiting).toHaveLength(3));
		waiting[2].resolve(new Response("done"));
		expect((await next).status).toBe(200);
	});

	it("keeps the slot until the whole answer is here, not only its head", async () => {
		const { page, waiting, running } = await twoRunning();
		let body: ReadableStreamDefaultController<Uint8Array>;
		const stream = new ReadableStream<Uint8Array>({
			start: (controller) => {
				body = controller;
			},
		});
		waiting[0].resolve(new Response(stream));
		await scheduler.wait(20);
		await expectProblem(await page.fetch(fight("{}", VISITOR_C)), 429, "busy", "5");
		body!.enqueue(new TextEncoder().encode("done"));
		body!.close();
		waiting[1].resolve(new Response("done"));
		expect(await (await running[0]).text()).toBe("done");
	});

	it.each([
		["the request to the container fails", () => Promise.reject(new Error("connection closed"))],
		["the service answers an error", async () => new Response("no", { status: 500 })],
		["the service refuses the key", async () => new Response("no", { status: 401 })],
		["the answer breaks off", async () => new Response(new ReadableStream({ pull: (c) => c.error(new Error("cut")) }))],
	])("frees the slot when %s", async (_name, answer) => {
		const { page, forward } = createPage();
		forward.mockImplementation(answer);
		for (let attempt = 0; attempt < 5; attempt++) {
			expect((await page.fetch(fight())).status).not.toBe(429);
		}
		expect(forward).toHaveBeenCalledTimes(5);
	});

	it("frees the slot when the container does not start", async () => {
		vi.spyOn(scheduler, "wait").mockResolvedValue(undefined);
		const { page, health } = createPage();
		health.mockResolvedValue(new Response(null, { status: 503 }));
		for (let attempt = 0; attempt < 3; attempt++) {
			await expectProblem(await page.fetch(fight()), 503, "unavailable");
		}
		health.mockResolvedValue(new Response(null, { status: 200 }));
		expect((await page.fetch(fight())).status).toBe(200);
	});
});

describe("a container that does not answer", () => {
	// Fake timers for the limits only: the hashes and the streams run as they always do.
	const fakeTimers = () => vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
	const silentBody = () => new Response(new ReadableStream());

	// The status of an answer that may not be there yet.
	function watch(answer: Promise<Response>) {
		const seen: { status?: number } = {};
		void answer.then((response) => (seen.status = response.status));
		return seen;
	}

	it.each([
		["nothing comes back", () => new Promise<Response>(() => {})],
		["the head comes and the body does not", async () => silentBody()],
	])("gives both slots back after 150 seconds when %s", async (_name, silence) => {
		fakeTimers();
		const { page, forward } = createPage();
		forward.mockImplementation(silence);
		const running = [page.fetch(fight("{}", VISITOR_A)), page.fetch(fight("{}", VISITOR_B))];
		const seen = running.map(watch);
		await vi.waitFor(() => expect(forward).toHaveBeenCalledTimes(2));
		await vi.advanceTimersByTimeAsync(149_000);
		await expectProblem(await page.fetch(fight("{}", VISITOR_C)), 429, "busy", "5");
		expect(seen).toEqual([{}, {}]);
		await vi.advanceTimersByTimeAsync(1_000);
		for (const answer of running) await expectProblem(await answer, 502, "failed");
		// The container is told that nobody waits any more.
		expect(forward.mock.calls.map(([sent]) => sent.signal.aborted)).toEqual([true, true]);
		forward.mockImplementation(async () => new Response("done"));
		expect((await page.fetch(fight("{}", VISITOR_C))).status).toBe(200);
	});

	it("does not give a slot back a second time when the late answer comes", async () => {
		fakeTimers();
		const { page, forward } = createPage();
		const late = holdAnswers(forward);
		const first = [page.fetch(fight("{}", VISITOR_A)), page.fetch(fight("{}", VISITOR_B))];
		await vi.waitFor(() => expect(late).toHaveLength(2));
		await vi.advanceTimersByTimeAsync(150_000);
		for (const answer of first) await expectProblem(await answer, 502, "failed");
		late[0].resolve(new Response("too late"));
		late[1].reject(new Error("too late"));
		await vi.advanceTimersByTimeAsync(10);
		const next = [1, 2, 3].map(() => page.fetch(fight("{}", VISITOR_C)));
		await vi.waitFor(() => expect(late).toHaveLength(4));
		await vi.advanceTimersByTimeAsync(10);
		expect(forward).toHaveBeenCalledTimes(4);
		late.slice(2).forEach(({ resolve }) => resolve(new Response("done")));
		expect((await Promise.all(next)).map((answer) => answer.status).sort()).toEqual([200, 200, 429]);
	});

	it("counts the 150 seconds from handing over the fight, not from the start of the container", async () => {
		fakeTimers();
		const { page, health, forward } = createPage();
		const after = (milliseconds: number, status: number) => () =>
			new Promise<Response>((resolve) => setTimeout(() => resolve(new Response(null, { status })), milliseconds));
		health.mockImplementation(after(100_000, 200));
		forward.mockImplementation(after(100_000, 200));
		const answer = page.fetch(fight());
		await vi.waitFor(() => expect(health).toHaveBeenCalled());
		await vi.advanceTimersByTimeAsync(100_000);
		await vi.waitFor(() => expect(forward).toHaveBeenCalled());
		await vi.advanceTimersByTimeAsync(100_000);
		expect((await answer).status).toBe(200);
	});

	it("gives a list up after 30 seconds", async () => {
		fakeTimers();
		const { page, forward } = createPage();
		forward.mockImplementation(() => new Promise<Response>(() => {}));
		const answer = page.fetch(request(MONSTERS));
		const seen = watch(answer);
		await vi.waitFor(() => expect(forward).toHaveBeenCalled());
		await vi.advanceTimersByTimeAsync(29_000);
		expect(seen).toEqual({});
		await vi.advanceTimersByTimeAsync(1_000);
		await expectProblem(await answer, 502, "failed");
	});
});

describe("the size of a fight", () => {
	const headers = (length?: string) => ({ "X-Visitor-Key": VISITOR, ...(length && { "Content-Length": length }) });
	const sized = (bytes: number) => "x".repeat(bytes);
	// A body in pieces, which carries no length of its own.
	const streamed = (bytes: number) =>
		new ReadableStream<Uint8Array>({
			start: (controller) => {
				for (let left = bytes; left > 0; left -= 1000) {
					controller.enqueue(new Uint8Array(Math.min(left, 1000)).fill(120));
				}
				controller.close();
			},
		});
	const post = (body: BodyInit, length?: string) =>
		request(FIGHT, { method: "POST", body, headers: headers(length) });

	it.each([
		["a text", () => sized(BODY_LIMIT)],
		["a stream", () => streamed(BODY_LIMIT)],
	])("takes 64 KB as %s, whole", async (_name, body) => {
		const { page, forward } = createPage();
		expect((await page.fetch(post(body()))).status).toBe(200);
		expect(await forward.mock.calls[0][0].text()).toBe(sized(BODY_LIMIT));
	});

	it.each([
		["a text", () => sized(BODY_LIMIT + 1), undefined],
		["a stream without a length", () => streamed(BODY_LIMIT + 1), undefined],
		["a stream that claims to be short", () => streamed(BODY_LIMIT + 1), "2"],
		["a text that claims to be short", () => sized(BODY_LIMIT + 1), "2"],
	])("answers 413 to one byte more, %s, without the Durable Object", async (_name, body, length) => {
		const { page, getByName, container } = createPage();
		await expectProblem(await page.fetch(post(body(), length)), 413, "payload-too-large");
		expect(getByName).not.toHaveBeenCalled();
		expect(container.start).not.toHaveBeenCalled();
	});

	it("goes by what arrives, not by what the header says", async () => {
		const { page } = createPage();
		expect((await page.fetch(post("{}", "1000000"))).status).toBe(200);
	});

	it("stops reading once it is over, long before the body ends", async () => {
		const { page } = createPage();
		const cancel = vi.fn();
		let pulls = 0;
		// Ends after a megabyte, so that a reader without a limit fails here and does not run on.
		const long = new ReadableStream<Uint8Array>({
			pull: (controller) => {
				if (++pulls > 1024) controller.close();
				else controller.enqueue(new Uint8Array(1024));
			},
			cancel,
		});
		await expectProblem(await page.fetch(post(long)), 413, "payload-too-large");
		expect(pulls).toBeLessThan(80);
		await vi.waitFor(() => expect(cancel).toHaveBeenCalled());
	});
});

describe("answers", () => {
	it.each([200, 400, 403, 413, 422, 429, 500, 503])("passes on a %d with its body and little else", async (status) => {
		const { page, forward } = createPage();
		forward.mockResolvedValue(
			new Response(`{"status":${status}}`, {
				status,
				headers: { "Content-Type": "application/json", "Retry-After": "7", "Set-Cookie": "a=b", "X-Test": "x" },
			}),
		);
		const response = await page.fetch(fight());
		expect(response.status).toBe(status);
		expect(Object.fromEntries(response.headers)).toEqual({ "content-type": "application/json", "retry-after": "7" });
		expect(await response.text()).toBe(`{"status":${status}}`);
	});

	it("says restarting when the container does not know the key", async () => {
		const { page, forward } = createPage();
		forward.mockResolvedValue(new Response("unauthorized", { status: 401 }));
		await expectProblem(await page.fetch(fight()), 503, "restarting", "60");
	});

	it("says restarting to a list the container does not know the key of", async () => {
		const { page, forward } = createPage();
		forward.mockResolvedValue(new Response("unauthorized", { status: 401 }));
		await expectProblem(await page.fetch(request(MONSTERS)), 503, "restarting", "60");
	});

	it("never restarts the container because of a 401, whoever was refused", async () => {
		const { page, forward, container, object } = createPage();
		forward.mockImplementation(async () => new Response("unauthorized", { status: 401 }));
		const owner = () => object.fetch(new Request(`https://example.com${MONSTERS}`, { headers: { "X-API-Key": "wrong" } }));
		for (let round = 0; round < 3; round++) {
			await page.fetch(fight());
			await page.fetch(request(MONSTERS));
			expect((await owner()).status).toBe(401);
		}
		expect(forward).toHaveBeenCalledTimes(9);
		expect(container.start).toHaveBeenCalledOnce();
		expect(container.destroy).not.toHaveBeenCalled();
	});

	it("answers a fixed text when the request to the container fails", async () => {
		const { page, forward } = createPage();
		forward.mockRejectedValue(new Error("10.0.0.7 refused"));
		expect(await expectProblem(await page.fetch(fight()), 502, "failed")).not.toContain("10.0.0.7");
		expect(await expectProblem(await page.fetch(request(MONSTERS)), 502, "failed")).not.toContain("10.0.0.7");
	});

	it("answers 502 when the Durable Object cannot be called", async () => {
		const { page, getByName } = createPage();
		getByName.mockReturnValue({
			pageFight: () => Promise.reject(new Error("reset")),
			pageList: () => Promise.reject(new Error("reset")),
		} as never);
		await expectProblem(await page.fetch(fight()), 502, "failed");
		await expectProblem(await page.fetch(request(MONSTERS)), 502, "failed");
	});
});

describe("a container with other keys or another image", () => {
	const health = () => new Request("https://example.com/actuator/health");

	it("is restarted before the request goes in", async () => {
		const { page, container, forward } = createPage({ running: true });
		expect((await page.fetch(fight())).status).toBe(200);
		expect(container.destroy).toHaveBeenCalledOnce();
		expect(container.start).toHaveBeenCalledOnce();
		expect(container.destroy.mock.invocationCallOrder[0]).toBeLessThan(container.start.mock.invocationCallOrder[0]);
		expect(container.start.mock.invocationCallOrder[0]).toBeLessThan(forward.mock.invocationCallOrder[0]);
		// The new container's exit is watched like any other.
		expect(container.monitor).toHaveBeenCalledTimes(2);
	});

	it("is restarted once after a rotation, also for the default export, and then left alone", async () => {
		const storage = new Map<string, unknown>();
		const before = createContainer(false, "old-key", storage);
		await before.object.fetch(health());
		// A deploy makes a new Durable Object over the same storage, while the container may run on.
		const after = createContainer(true, "new-key", storage);
		await Promise.all([after.object.fetch(health()), after.object.fetch(health())]);
		await after.object.fetch(health());
		expect(after.container.destroy).toHaveBeenCalledOnce();
		expect(after.container.start).toHaveBeenCalledOnce();
		expect(after.container.start.mock.calls[0][0].env.SIM_API_KEYS).toBe(`new-key,${await pageKey("new-key")}`);
	});

	it("is also one that was started after a change of any key, not only the first", async () => {
		const storage = new Map<string, unknown>();
		await createContainer(false, "key-1,leaked", storage).object.fetch(health());
		const after = createContainer(true, "key-1", storage);
		await after.object.fetch(health());
		expect(after.container.destroy).toHaveBeenCalledOnce();
	});

	it("is also one that runs an older image, and is restarted once with the new one", async () => {
		const storage = new Map<string, unknown>();
		await createContainer(false, "key-1", storage).object.fetch(health());
		const image = "registry.cloudflare.com/example/image@sha256:def";
		const after = createContainer(true, "key-1", storage);
		after.container.images.base = image;
		await Promise.all([after.object.fetch(health()), after.object.fetch(health())]);
		await after.object.fetch(health());
		expect(after.container.destroy).toHaveBeenCalledOnce();
		expect(after.container.start).toHaveBeenCalledOnce();
		expect(after.container.start.mock.calls[0][0]).toMatchObject({ image });
	});

	it("is left running when keys and image are the same, and only a hash of them is stored", async () => {
		const storage = new Map<string, unknown>();
		await createContainer(false, "key-1,key-2", storage).object.fetch(health());
		const after = createContainer(true, "key-1,key-2", storage);
		await after.object.fetch(health());
		expect(after.container.destroy).not.toHaveBeenCalled();
		expect(after.container.start).not.toHaveBeenCalled();
		expect([...storage.values()]).toEqual([await startFingerprint(`key-1,key-2,${KEY_OF_KEY_1}`, after.container.images.base)]);
		expect([...storage.values()][0]).toMatch(/^[0-9a-f]{64}$/);
	});

	it("is restarted once when the owner, a fight and a list come together", async () => {
		const { page, object, container } = createPage({ running: true });
		const answers = await Promise.all([object.fetch(health()), page.fetch(fight()), page.fetch(request(MONSTERS))]);
		expect(answers.map((answer) => answer.status)).toEqual([200, 200, 200]);
		expect(container.destroy).toHaveBeenCalledOnce();
		expect(container.start).toHaveBeenCalledOnce();
	});

	it("is not started before the fingerprint of its keys is stored", async () => {
		const { object, container, put } = createPage();
		let written = () => {};
		put.mockImplementationOnce(() => new Promise<void>((resolve) => (written = resolve)));
		const answer = object.fetch(health());
		await vi.waitFor(() => expect(put).toHaveBeenCalled());
		await scheduler.wait(20);
		expect(container.start).not.toHaveBeenCalled();
		written();
		expect((await answer).status).toBe(200);
		expect(container.start).toHaveBeenCalledOnce();
	});

	it("is neither started nor destroyed over and over while the fingerprint cannot be stored", async () => {
		const { page, object, container, put } = createPage();
		put.mockRejectedValue(new Error("storage is down"));
		for (let attempt = 0; attempt < 3; attempt++) {
			await expectProblem(await page.fetch(fight()), 503, "unavailable");
			await expect(object.fetch(health())).rejects.toThrow("storage is down");
		}
		expect(container.start).not.toHaveBeenCalled();
		expect(container.destroy).not.toHaveBeenCalled();
	});

	// A container that does not stop: destroy never returns, or returns and the container runs on.
	it.each([
		["destroy does not return", () => new Promise<void>(() => {})],
		["it runs on after destroy", async () => {}],
	])("is given 30 seconds to stop, then everybody hears restarting, when %s", async (_name, destroy) => {
		vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
		const { page, object, container, forward } = createPage({ running: true });
		container.destroy.mockImplementation(destroy);
		const answers = [object.fetch(health()), page.fetch(fight()), page.fetch(request(MONSTERS))];
		let answered = 0;
		for (const answer of answers) void answer.then(() => answered++);
		await vi.waitFor(() => expect(container.destroy).toHaveBeenCalled());
		await vi.advanceTimersByTimeAsync(29_000);
		expect(answered).toBe(0);
		await vi.advanceTimersByTimeAsync(1_000);
		for (const answer of answers) await expectProblem(await answer, 503, "restarting", "60");
		expect(container.start).not.toHaveBeenCalled();
		expect(forward).not.toHaveBeenCalled();
		// The next request tries again, and gets through once the container is gone.
		container.destroy.mockImplementation(async () => {
			container.running = false;
			container.monitor.mockImplementation(async () => {});
		});
		const next = object.fetch(health());
		await vi.waitFor(() => expect(container.destroy).toHaveBeenCalledTimes(2));
		await vi.advanceTimersByTimeAsync(30_000);
		expect((await next).status).toBe(200);
		expect(container.start).toHaveBeenCalledOnce();
	});

	it("goes on after 30 seconds when it has stopped and only the report of its exit is missing", async () => {
		vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
		const { object, container } = createPage({ running: true });
		container.destroy.mockImplementation(async () => {
			container.running = false;
		});
		const answer = object.fetch(health());
		await vi.waitFor(() => expect(container.destroy).toHaveBeenCalled());
		await vi.advanceTimersByTimeAsync(30_000);
		expect((await answer).status).toBe(200);
		expect(container.start).toHaveBeenCalledOnce();
		// The new container is watched, not the old one still.
		expect(container.monitor).toHaveBeenCalledTimes(2);
	});

	it("is tried again when the restart fails", async () => {
		const { page, container } = createPage({ running: true });
		container.destroy.mockRejectedValueOnce(new Error("busy"));
		await expectProblem(await page.fetch(fight()), 503, "unavailable");
		expect((await page.fetch(fight())).status).toBe(200);
		expect(container.destroy).toHaveBeenCalledTimes(2);
		expect(container.start).toHaveBeenCalledOnce();
	});
});

describe("the default export", () => {
	it("passes the caller's own key on, and knows neither the switch nor the slots", async () => {
		const { env, forward } = createPage({ partyPage: "off" });
		const waiting = holdAnswers(forward);
		const answers = [1, 2, 3].map(() =>
			worker.request(
				`http://example.com${FIGHT}`,
				{ method: "POST", body: "{}", headers: { "X-API-Key": "key-2", "X-Visitor-Key": VISITOR, Authorization: "Bearer t" } },
				env,
			),
		);
		await vi.waitFor(() => expect(waiting).toHaveLength(3));
		waiting.forEach(({ resolve }) => resolve(new Response("done")));
		expect((await Promise.all(answers)).map((answer) => answer.status)).toEqual([200, 200, 200]);
		expect(forward.mock.calls[0][0].headers.get("X-API-Key")).toBe("key-2");
		expect(forward.mock.calls[0][0].headers.get("X-Visitor-Key")).toBe(VISITOR);
		expect(forward.mock.calls[0][0].headers.get("Authorization")).toBe("Bearer t");
	});
});

describe("the deployed configuration", () => {
	// Comments stand on lines of their own in this file.
	const config = JSON.parse(productionConfig.replace(/^[\t ]*\/\/.*$/gm, ""));

	it("opens the entrance with 12 fights and 60 reads a minute for each visitor", () => {
		expect(config.vars).toEqual({ PARTY_PAGE: "on" });
		expect(config.ratelimits).toMatchObject([
			{ name: "PAGE_RUNS", simple: { limit: 12, period: 60 } },
			{ name: "PAGE_READS", simple: { limit: 60, period: 60 } },
		]);
		expect(new Set(config.ratelimits.map((limit: { namespace_id: string }) => limit.namespace_id)).size).toBe(2);
	});
});

// The real rate limit binding, Durable Object and calls between them; only the container is missing or faked.
describe("in the runtime", () => {
	const env = runtimeEnv as unknown as Env;
	const page = () => new PartyPage(createExecutionContext(), env);

	it("turns a visitor's 13th fight of a minute away", async () => {
		vi.spyOn(env.SIM_CONTAINER, "getByName").mockReturnValue({
			pageFight: async () => new Response("done"),
		} as never);
		const statuses: number[] = [];
		for (let attempt = 0; attempt < 13; attempt++) {
			statuses.push((await page().fetch(fight("{}", visitorKey("2")))).status);
		}
		expect(statuses).toEqual([...Array<number>(12).fill(200), 429]);
		expect((await page().fetch(fight("{}", visitorKey("3")))).status).toBe(200);
	});

	async function installContainer() {
		const sim = createContainer();
		sim.forward.mockImplementation(async (sent) => new Response(`${await sent.text()} ${sent.headers.get("X-API-Key")}`));
		await runInDurableObject(env.SIM_CONTAINER.getByName("sim"), (object) => {
			Object.defineProperty((object as unknown as { ctx: object }).ctx, "container", {
				value: sim.container,
				configurable: true,
			});
		});
		return sim;
	}

	it("has both slots free in a new Durable Object, and no third", async () => {
		const sim = await installContainer();
		let open = false;
		sim.forward.mockImplementation(async () => {
			// Waited for inside the Durable Object: it may not be woken from outside.
			while (!open) await scheduler.wait(5);
			return new Response("done");
		});
		const running = [VISITOR_A, VISITOR_B].map((visitor) => page().fetch(fight("{}", visitor)));
		await vi.waitFor(() => expect(sim.forward).toHaveBeenCalledTimes(2));
		await expectProblem(await page().fetch(fight("{}", VISITOR_C)), 429, "busy", "5");
		open = true;
		expect((await Promise.all(running)).map((answer) => answer.status)).toEqual([200, 200]);
	});

	it("carries a fight to the Durable Object and its answer back", async () => {
		const sim = await installContainer();
		const response = await page().fetch(fight('{"seed":2}', visitorKey("4")));
		expect(response.status).toBe(200);
		expect(await response.text()).toBe(`{"seed":2} ${KEY_OF_KEY_1}`);
		expect(sim.container.start.mock.calls[0][0].env.SIM_API_KEYS).toBe(`key-1,key-2,${KEY_OF_KEY_1}`);
	});
});
