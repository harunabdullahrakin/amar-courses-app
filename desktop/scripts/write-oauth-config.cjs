const { writeFileSync } = require('node:fs');

const clientId = process.env.GOOGLE_DESKTOP_CLIENT_ID?.trim();
const clientSecret = process.env.GOOGLE_DESKTOP_CLIENT_SECRET?.trim();
if (!clientId || !/^[a-zA-Z0-9.-]+\.apps\.googleusercontent\.com$/.test(clientId) || !clientSecret) {
  throw new Error('Configure GOOGLE_DESKTOP_CLIENT_ID and its Google installed-app credential before publishing.');
}
// Google Desktop OAuth clients are public. Only the installed-app PKCE credentials go here.
writeFileSync('amar-oauth.json', JSON.stringify({ clientId, clientSecret }), { mode: 0o600 });
