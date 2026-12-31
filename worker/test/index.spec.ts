import { createHmac } from "node:crypto";
import { afterEach, describe, expect, it, vi } from "vitest";
import worker from "../src/index";
import { containerKeys, startFingerprint } from "../src/party-page";
import { createContainer } from "./fake-container";

// HMAC-SHA256 of "party-page" with the made-up first key.
const PAGE_KEY = createHmac("sha256", "key-1").update("party-page").digest("hex");

function createEnv() {
	const fetch = vi.fn(async () => new Response("container response"));
	const getByName = vi.fn(() => ({ fetch }));
	const env = {
		SIM_CONTAINER: { getByName },
		CF_ACCOUNT_ID: "account",
		CF_D1_DATABASE_ID: "database",
		CF_API_TOKEN: "token",
		SIM_API_KEYS: "key-1,key-2",
	} as unknown as Env;
	return { env, fetch, getByName };
}

afterEach(() => vi.restoreAllMocks());

describe("Worker routes", () => {
	it("proxies every /api/v1 method and path to the single named instance", async () => {
		const { env, fetch, getByName } = createEnv();
		await worker.request(
			"http://example.com/api/v1/simulate/encounter",
			{ method: "POST", body: "{}" },
			env,
		);
		await worker.request("http://example.com/api/v1/reports/abc12345?x=1", undefined, env);
		await worker.request("http://example.com/api/v1/jobs/j1", { method: "DELETE" }, env);
		expect(getByName.mock.calls).toEqual([["sim"], ["sim"], ["sim"]]);
		const forwarded = fetch.mock.calls.map((call) => {
			const request = (call as unknown as [Request])[0];
			return [request.method, new URL(request.url).pathname + new URL(request.url).search];
		});
		expect(forwarded).toEqual([
			["POST", "/api/v1/simulate/encounter"],
			["GET", "/api/v1/reports/abc12345?x=1"],
			["DELETE", "/api/v1/jobs/j1"],
		]);
	});

	it("proxies the health check", async () => {
		const { env, getByName } = createEnv();
		const response = await worker.request("http://example.com/actuator/health", undefined, env);
		expect(response.status).toBe(200);
		expect(getByName).toHaveBeenCalledWith("sim");
	});

	it("returns 404 without a container for anything else", async () => {
		const { env, getByName } = createEnv();
		for (const path of ["/", "/actuator/info", "/v3/api-docs", "/api/v2/x", "/api/v1x"]) {
			const response = await worker.request(`http://example.com${path}`, undefined, env);
			expect(response.status).toBe(404);
		}
		expect(getByName).not.toHaveBeenCalled();
	});

	it("returns a useful 502 when the container fails", async () => {
		vi.spyOn(console, "error").mockImplementation(() => {});
		const { env, fetch } = createEnv();
		fetch.mockRejectedValue(new Error("container exited"));
		const response = await worker.request("http://example.com/api/v1/content/classes", undefined, env);
		expect(response.status).toBe(502);
		expect(await response.text()).toContain("Check the Worker logs");
	});
});

describe("Container lifecycle and proxy", () => {
	it("starts the named image with runtime size and environment", async () => {
		const { object, container } = createContainer();
		await object.fetch(new Request("https://example.com/actuator/health"));
		expect(container.start).toHaveBeenCalledWith({
			image: container.images.base,
			instance: "standard-4",
			enableInternet: true,
			env: {
				SERVER_PORT: "8080",
				CF_ACCOUNT_ID: "account",
				CF_D1_DATABASE_ID: "database",
				CF_API_TOKEN: "token",
				SIM_API_KEYS: `key-1,key-2,${PAGE_KEY}`,
			},
		});
		expect(container.setInactivityTimeout).toHaveBeenCalledWith(1_200_000);
	});

	it("shares startup and does not forward until the health check succeeds", async () => {
		const { object, container, health, forward } = createContainer();
		let ready: (response: Response) => void;
		health.mockImplementation(
			() =>
				new Promise((resolve) => {
					ready = resolve;
				}),
		);
		const first = object.fetch(new Request("https://example.com/one"));
		const second = object.fetch(new Request("https://example.com/two"));
		await vi.waitFor(() => expect(health).toHaveBeenCalledOnce());
		expect(container.start).toHaveBeenCalledOnce();
		expect(forward).not.toHaveBeenCalled();
		ready!(new Response(null, { status: 200 }));
		await Promise.all([first, second]);
		expect(forward).toHaveBeenCalledTimes(2);
	});

	it("retries connection failures and unhealthy responses", async () => {
		vi.spyOn(scheduler, "wait").mockResolvedValue(undefined);
		const { object, health, forward } = createContainer();
		health
			.mockRejectedValueOnce(new Error("not listening"))
			.mockResolvedValueOnce(new Response(null, { status: 503 }));
		await object.fetch(new Request("https://example.com/one"));
		expect(health).toHaveBeenCalledTimes(3);
		expect(forward).toHaveBeenCalledOnce();
	});

	it("bounds readiness retries and lets a later request recover", async () => {
		vi.spyOn(scheduler, "wait").mockResolvedValue(undefined);
		const { object, container, health, forward } = createContainer();
		health.mockResolvedValue(new Response(null, { status: 503 }));
		await expect(
			object.fetch(new Request("https://example.com/one")),
		).rejects.toThrow("did not become ready");
		expect(health).toHaveBeenCalledTimes(120);
		expect(forward).not.toHaveBeenCalled();
		health.mockResolvedValue(new Response(null, { status: 200 }));
		await object.fetch(new Request("https://example.com/one"));
		expect(container.start).toHaveBeenCalledOnce();
		expect(forward).toHaveBeenCalledOnce();
	});

	it("preserves method, path, query, body and response", async () => {
		const { object, forward, storage, container } = createContainer(true);
		// A container that was started with today's keys and image.
		const today = await startFingerprint(await containerKeys("key-1,key-2"), container.images.base);
		storage.set("keys-fingerprint", today);
		const upstream = new Response("result", {
			status: 201,
			headers: { "X-Test": "yes" },
		});
		forward.mockResolvedValue(upstream);
		const response = await object.fetch(
			new Request("https://example.com/data?q=1", {
				method: "POST",
				body: "payload",
				headers: { Host: "example.com" },
			}),
		);
		const request = forward.mock.calls[0][0];
		expect(request.url).toBe("http://container/data?q=1");
		expect(request.method).toBe("POST");
		expect(request.headers.has("host")).toBe(false);
		expect(await request.text()).toBe("payload");
		expect(response).toBe(upstream);
		expect(container.destroy).not.toHaveBeenCalled();
		expect(container.start).not.toHaveBeenCalled();
	});

	it("does not replay a failed application request", async () => {
		const { object, forward } = createContainer();
		forward.mockRejectedValue(new Error("connection closed"));
		await expect(
			object.fetch(new Request("https://example.com/error")),
		).rejects.toThrow("connection closed");
		expect(forward).toHaveBeenCalledOnce();
	});

	it("observes failure and restarts on the next request", async () => {
		const logged = vi.spyOn(console, "error").mockImplementation(() => {});
		const { object, container, waitUntil, fail } = createContainer();
		await object.fetch(new Request("https://example.com/one"));
		fail();
		await waitUntil.mock.calls[0][0];
		expect(logged).toHaveBeenCalledWith("Container failed:", expect.any(Error));
		await object.fetch(new Request("https://example.com/one"));
		expect(container.start).toHaveBeenCalledTimes(2);
		expect(container.monitor).toHaveBeenCalledTimes(2);
	});

	it("observes successful exit", async () => {
		const logged = vi.spyOn(console, "log").mockImplementation(() => {});
		const { object, waitUntil, exit } = createContainer();
		await object.fetch(new Request("https://example.com/one"));
		exit();
		await waitUntil.mock.calls[0][0];
		expect(logged).toHaveBeenCalledWith("Container exited successfully");
	});
});
