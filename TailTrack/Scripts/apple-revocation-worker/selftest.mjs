// Offline check of the client-secret signing: signs with a throwaway key and
// verifies the JWT with the matching public key. Never contacts Apple.
//   node selftest.mjs
import { generateKeyPairSync, verify } from "node:crypto";
import { makeClientSecret } from "./worker.js";

const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const env = {
  APPLE_TEAM_ID: "TEAM123456", APPLE_KEY_ID: "KEY1234567", APPLE_CLIENT_ID: "com.example.app",
  APPLE_PRIVATE_KEY: privateKey.export({ type: "pkcs8", format: "pem" }),
};
const jwt = await makeClientSecret(env, 1_800_000_000);
const [h, c, s] = jwt.split(".");
const dec = (x) => JSON.parse(Buffer.from(x, "base64url").toString());
const ok = verify("sha256", Buffer.from(`${h}.${c}`), { key: publicKey, dsaEncoding: "ieee-p1363" }, Buffer.from(s, "base64url"));
const header = dec(h), claims = dec(c);
const checks = [
  ["signature verifies", ok], ["alg ES256", header.alg === "ES256"], ["kid", header.kid === "KEY1234567"],
  ["iss", claims.iss === "TEAM123456"], ["aud", claims.aud === "https://appleid.apple.com"],
  ["sub", claims.sub === "com.example.app"], ["exp within 6 months", claims.exp - claims.iat <= 15777000],
];
for (const [name, pass] of checks) console.log(pass ? "PASS" : "FAIL", name);
process.exit(checks.every(([, p]) => p) ? 0 : 1);
