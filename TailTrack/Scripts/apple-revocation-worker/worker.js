// TailTrack — Sign in with Apple token service (Cloudflare Worker).
//
// Why this exists: Apple's /auth/token and /auth/revoke calls need a "client
// secret", a short-lived JWT signed with your Sign in with Apple private key
// (.p8). That key must never be inside the app, so this ~100-line function
// holds it and does the two Apple calls on the app's behalf.
//
//   POST /token   {"authorizationCode": "..."}  ->  {"refreshToken": "..."}
//   POST /revoke  {"token": "..."}              ->  {"revoked": true}
//
// It stores nothing and logs nothing. Secrets (set with `wrangler secret put`):
//   APPLE_TEAM_ID, APPLE_KEY_ID, APPLE_CLIENT_ID (the app's bundle ID),
//   APPLE_PRIVATE_KEY (the full contents of the .p8 file).

const APPLE = "https://appleid.apple.com";

const b64url = (bytes) =>
  btoa(String.fromCharCode(...new Uint8Array(bytes)))
    .replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

const textB64url = (s) => b64url(new TextEncoder().encode(s));

function pemToPkcs8(pem) {
  const body = pem.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  return Uint8Array.from(atob(body), (c) => c.charCodeAt(0));
}

/** The ES256-signed client secret Apple requires (valid for 5 minutes). */
export async function makeClientSecret(env, nowSeconds = Math.floor(Date.now() / 1000)) {
  const header = { alg: "ES256", kid: env.APPLE_KEY_ID, typ: "JWT" };
  const claims = {
    iss: env.APPLE_TEAM_ID,
    iat: nowSeconds,
    exp: nowSeconds + 300,
    aud: APPLE,
    sub: env.APPLE_CLIENT_ID,
  };
  const signingInput = `${textB64url(JSON.stringify(header))}.${textB64url(JSON.stringify(claims))}`;
  const key = await crypto.subtle.importKey(
    "pkcs8", pemToPkcs8(env.APPLE_PRIVATE_KEY),
    { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  // WebCrypto returns the raw r||s form that JWT ES256 expects.
  const signature = await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(signingInput));
  return `${signingInput}.${b64url(signature)}`;
}

const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), { status, headers: { "content-type": "application/json" } });

async function appleForm(path, fields) {
  return fetch(`${APPLE}${path}`, {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams(fields),
  });
}

export default {
  async fetch(request, env) {
    if (request.method !== "POST") return json({ error: "POST only" }, 405);
    const path = new URL(request.url).pathname.replace(/\/+$/, "");
    const body = await request.json().catch(() => null);
    if (!body || typeof body !== "object") return json({ error: "bad request" }, 400);

    const clientSecret = await makeClientSecret(env);
    const base = { client_id: env.APPLE_CLIENT_ID, client_secret: clientSecret };

    if (path.endsWith("/token")) {
      if (typeof body.authorizationCode !== "string" || !body.authorizationCode) return json({ error: "missing code" }, 400);
      const res = await appleForm("/auth/token", { ...base, code: body.authorizationCode, grant_type: "authorization_code" });
      if (!res.ok) return json({ error: "apple rejected the code" }, 502);
      const data = await res.json();
      if (!data.refresh_token) return json({ error: "no refresh token" }, 502);
      return json({ refreshToken: data.refresh_token });
    }

    if (path.endsWith("/revoke")) {
      if (typeof body.token !== "string" || !body.token) return json({ error: "missing token" }, 400);
      const res = await appleForm("/auth/revoke", { ...base, token: body.token, token_type_hint: "refresh_token" });
      if (res.ok) return json({ revoked: true });
      // A token that is already revoked or expired is as good as revoked: don't make the app retry forever.
      const data = await res.json().catch(() => ({}));
      if (data.error === "invalid_grant") return json({ revoked: true, note: "already invalid" });
      return json({ error: "apple could not revoke" }, 502);
    }

    return json({ error: "not found" }, 404);
  },
};
