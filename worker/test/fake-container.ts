import { vi } from "vitest";
import { SimContainer } from "../src/index";

/** A SimContainer whose only fake part is the runtime's container and its storage. Keys are made up. */
export function createContainer(running = false, simApiKeys = "key-1,key-2", storage = new Map<string, unknown>()) {
	const health = vi.fn(async () => new Response(null, { status: 200 }));
	const forward = vi.fn(async (_request: Request) => new Response("upstream"));
	let resolveExit: () => void;
	let rejectExit: (error: Error) => void;
	const container = {
		running,
		images: { base: "registry.cloudflare.com/example/image@sha256:abc" },
		start: vi.fn((_options: { env: Record<string, string> }) => {
			container.running = true;
		}),
		setInactivityTimeout: vi.fn(async (_milliseconds: number) => {
			if (!container.running) throw new Error("no container to set a timeout on");
		}),
		monitor: vi.fn(
			() =>
				new Promise<void>((resolve, reject) => {
					resolveExit = resolve;
					rejectExit = reject;
				}),
		),
		// As at runtime, the exit is seen after destroy has returned.
		destroy: vi.fn(async () => {
			container.running = false;
			setTimeout(() => resolveExit?.(), 0);
		}),
		getTcpPort: vi.fn(() => ({
			fetch: (request: Request | string) =>
				typeof request === "string" ? health() : forward(request),
		})),
	};
	const waitUntil = vi.fn();
	const put = vi.fn(async (key: string, value: unknown) => {
		storage.set(key, value);
	});
	const env = {
		CF_ACCOUNT_ID: "account",
		CF_D1_DATABASE_ID: "database",
		CF_API_TOKEN: "token",
		SIM_API_KEYS: simApiKeys,
	};
	// Replace only the runtime container boundary, preserving the class methods.
	const object: SimContainer = Object.create(SimContainer.prototype);
	Object.defineProperty(object, "ctx", {
		value: {
			container,
			waitUntil,
			storage: { get: async (key: string) => storage.get(key), put },
			id: { toString: () => "test-instance" },
		},
	});
	Object.defineProperty(object, "env", { value: env });
	// Set by the constructor, which Object.create does not run.
	Object.defineProperty(object, "pageFights", { value: 0, writable: true });
	return {
		object,
		container,
		storage,
		put,
		health,
		forward,
		waitUntil,
		exit: () => {
			container.running = false;
			resolveExit();
		},
		fail: () => {
			container.running = false;
			rejectExit(new Error("exit code 1"));
		},
	};
}
