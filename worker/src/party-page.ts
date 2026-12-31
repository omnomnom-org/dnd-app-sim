// The entrance through which the Party Builder page of another project plays fights. PartyPage is a named entrypoint: it has
// no address on the Internet, only a Worker or Pages project of the same account that binds it can call it.
import { WorkerEntrypoint } from "cloudflare:workers";

// Jobs and rate-limit buckets live in one JVM, so every request goes to the same named instance.
export const INSTANCE_NAME = "sim";

export const FIGHT_PATH = "/api/v1/simulate/encounter";
const LIST_PATHS: ReadonlySet<string> = new Set([
	"/api/v1/content/monsters",
	"/api/v1/content/weapons",
	"/api/v1/content/armors",
	"/api/v1/content/spells",
	"/api/v1/content/feats",
	"/api/v1/content/items",
	"/api/v1/content/species",
]);

// The largest fight that is taken in. A Durable Object has little memory, and it serves the owner too.
const BODY_LIMIT = 64 * 1024;
// The page's Function names a visitor by a hash. One form only: a second spelling would be counted as a second visitor.
const VISITOR_KEY = /^[0-9a-f]{64}$/;

// The text the page's key is derived with. A new text is a new key.
const PAGE_KEY_TEXT = "party-page";

type Problem = { status: number; title: string; detail: string; retryAfter?: number };

// Every answer this entrance makes itself. The texts are fixed: nothing from a request or an error goes into them.
const PROBLEMS = {
	"bad-request": { status: 400, title: "Bad Request", detail: "X-Visitor-Key must be 64 lower-case hex characters." },
	"not-found": { status: 404, title: "Not Found", detail: "There is nothing at this address." },
	"payload-too-large": { status: 413, title: "Content Too Large", detail: "A fight may be 64 KB at most." },
	"rate-limited": {
		status: 429,
		title: "Too Many Requests",
		detail: "Too many requests from this visitor. Try again in a minute.",
		retryAfter: 60,
	},
	busy: {
		status: 429,
		title: "Too Many Requests",
		detail: "Other fights are being played. Try again in a moment.",
		retryAfter: 5,
	},
	closed: { status: 503, title: "Service Unavailable", detail: "The party page entrance is closed." },
	restarting: {
		status: 503,
		title: "Service Unavailable",
		detail: "The simulator is restarting. Try again in a minute.",
		retryAfter: 60,
	},
	unavailable: { status: 503, title: "Service Unavailable", detail: "The simulator did not start. Try again." },
	failed: { status: 502, title: "Bad Gateway", detail: "The simulator could not answer." },
} satisfies Record<string, Problem>;

export function problem(code: keyof typeof PROBLEMS): Response {
	const { status, title, detail, retryAfter }: Problem = PROBLEMS[code];
	const headers = new Headers({ "Content-Type": "application/problem+json" });
	if (retryAfter) headers.set("Retry-After", String(retryAfter));
	const type = `urn:dnd-app-sim:problem:${code}`;
	return new Response(JSON.stringify({ type, title, status, detail, code }), { status, headers });
}

const hex = (bytes: ArrayBuffer) =>
	Array.from(new Uint8Array(bytes), (byte) => byte.toString(16).padStart(2, "0")).join("");

const utf8 = (text: string) => new TextEncoder().encode(text);

/**
 * The key the page's requests are sent with: derived from the owner's first key, so that there is no further secret to keep
 * and a rotation changes it too. None without an owner key: a key derived from nothing could be computed by anybody.
 * It must not be logged or answered.
 */
export async function pageKey(simApiKeys = ""): Promise<string | undefined> {
	// Blank entries are skipped, as the service skips them.
	const first = simApiKeys
		.split(",")
		.map((key) => key.trim())
		.find((key) => key !== "");
	if (!first) return undefined;
	const hmac = { name: "HMAC", hash: "SHA-256" };
	const secret = await crypto.subtle.importKey("raw", utf8(first), hmac, false, ["sign"]);
	return hex(await crypto.subtle.sign("HMAC", secret, utf8(PAGE_KEY_TEXT)));
}

/** The keys the container is started with: the owner's, unchanged and first, then the page's. */
export async function containerKeys(simApiKeys: string): Promise<string> {
	const derived = await pageKey(simApiKeys);
	return derived ? `${simApiKeys},${derived}` : simApiKeys;
}

/** Tells whether a running container still has today's keys and image, without storing the keys. */
export async function startFingerprint(keys: string, image: string): Promise<string> {
	return hex(await crypto.subtle.digest("SHA-256", utf8(`${image}\n${keys}`)));
}

// The body, or nothing once it has grown past the limit: counted as it arrives, whatever a length header says.
async function bodyWithinLimit(request: Request): Promise<ArrayBuffer | undefined> {
	const chunks: Uint8Array[] = [];
	let size = 0;
	for await (const chunk of (request.body as ReadableStream<Uint8Array> | null) ?? []) {
		size += chunk.byteLength;
		if (size > BODY_LIMIT) return undefined;
		chunks.push(chunk);
	}
	return new Blob(chunks).arrayBuffer();
}

async function answer(request: Request, env: Env): Promise<Response> {
	if (env.PARTY_PAGE !== "on") return problem("closed");

	// Only exact paths pass, after the URL parser has resolved any dot segments.
	const { pathname, search } = new URL(request.url);
	const fight = request.method === "POST" && pathname === FIGHT_PATH;
	const list = request.method === "GET" && LIST_PATHS.has(pathname);
	if (!fight && !list) return problem("not-found");

	const visitor = request.headers.get("X-Visitor-Key");
	if (!visitor || !VISITOR_KEY.test(visitor)) return problem("bad-request");
	const limit = fight ? env.PAGE_RUNS : env.PAGE_READS;
	if (!(await limit.limit({ key: visitor })).success) return problem("rate-limited");

	// Nothing else of the caller's request goes on: not its headers, and with a fight not its query.
	const simulator = () => env.SIM_CONTAINER.getByName(INSTANCE_NAME);
	if (!fight) return await simulator().pageList(pathname + search);
	const body = await bodyWithinLimit(request);
	return body ? await simulator().pageFight(body) : problem("payload-too-large");
}

// Its one method is fetch: every method of an entrypoint can be called by whoever binds it, so nothing else goes here.
export class PartyPage extends WorkerEntrypoint<Env> {
	async fetch(request: Request): Promise<Response> {
		try {
			return await answer(request, this.env);
		} catch {
			// The error itself is not logged: it may quote the request.
			console.error("party-page: request failed, status 502");
			return problem("failed");
		}
	}
}
