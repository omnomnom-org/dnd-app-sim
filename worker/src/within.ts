export class TimedOut extends Error {}

// The work's outcome, or a TimedOut once the time is up: its signal is aborted, and what it brings later is dropped.
export async function within<T>(milliseconds: number, work: (signal: AbortSignal) => Promise<T>): Promise<T> {
	const expiry = new AbortController();
	let timer: number | null = null;
	const expired = new Promise<never>((_resolve, reject) => {
		timer = setTimeout(() => {
			const reason = new TimedOut(`No answer within ${milliseconds} ms`);
			reject(reason);
			expiry.abort(reason);
		}, milliseconds);
	});
	try {
		return await Promise.race([work(expiry.signal), expired]);
	} finally {
		clearTimeout(timer);
	}
}
