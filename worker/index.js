// Upload gate for the forecast files. It can only write forecasts to the public
// bucket and their history to a private one, so the capture job needs no Cloudflare account key.
// It is also the clock of the capture: GitHub's own schedule never fired.
const CAPTURE = "https://api.github.com/repos/hesenger/sail-weather/actions/workflows/forecast.yml/dispatches";
const PATH = /^\/(v1\/runs\/\d{8}T\d{4}Z\/[+-]\d{2}[+-]\d{3}(?:-air)?\.bin|v1\/(?:index|rain|rain-us-(?:west|central|east))\.json)$/;
const HISTORY = /^\/history\/(\d{8}T\d{4}Z\.json)$/;
const MAX_BYTES = 2_000_000;

async function sameSecret(a, b) {
  const enc = new TextEncoder();
  const [x, y] = await Promise.all([a, b].map((s) => crypto.subtle.digest("SHA-256", enc.encode(s))));
  return crypto.subtle.timingSafeEqual(x, y);
}

export default {
  async fetch(request, env) {
    const given = request.headers.get("Authorization") ?? "";
    if (!env.UPLOAD_TOKEN || !(await sameSecret(given, `Bearer ${env.UPLOAD_TOKEN}`))) {
      return new Response("unauthorized\n", { status: 401 });
    }
    const { pathname } = new URL(request.url);
    const match = PATH.exec(pathname);
    const history = HISTORY.exec(pathname);
    if (request.method !== "PUT" || !(match || history)) return new Response("not found\n", { status: 404 });
    const size = Number(request.headers.get("Content-Length"));
    if (!(size > 0 && size <= MAX_BYTES)) return new Response("bad size\n", { status: 413 });
    if (history) {
      await env.HISTORY.put(history[1], request.body, { httpMetadata: { contentType: "application/json" } });
      return new Response("ok\n");
    }
    const age = match[1] === "v1/index.json" ? 300 : match[1].startsWith("v1/rain") ? 120 : 0;
    await env.DATA.put(match[1], request.body, {
      httpMetadata: {
        contentType: age ? "application/json" : "application/octet-stream",
        cacheControl: age ? `public, max-age=${age}` : "public, max-age=604800, immutable",
      },
    });
    return new Response("ok\n");
  },

  // The token can only start the workflows of this repository.
  async scheduled(event, env) {
    const response = await fetch(CAPTURE, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${env.GITHUB_TOKEN}`,
        Accept: "application/vnd.github+json",
        "User-Agent": "sail-weather",
      },
      body: JSON.stringify({ ref: "main" }),
    });
    if (!response.ok) throw new Error(`GitHub answered ${response.status}`);
  },
};
