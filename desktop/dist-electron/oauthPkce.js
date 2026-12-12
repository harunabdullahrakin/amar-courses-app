"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.generatePkcePair = generatePkcePair;
exports.buildGoogleAuthUrl = buildGoogleAuthUrl;
exports.signInWithGooglePkce = signInWithGooglePkce;
exports.exchangeCodeForIdToken = exchangeCodeForIdToken;
const node_crypto_1 = __importDefault(require("node:crypto"));
const node_http_1 = __importDefault(require("node:http"));
const node_url_1 = require("node:url");
function generatePkcePair() {
    const verifier = toBase64Url(node_crypto_1.default.randomBytes(48));
    const challenge = toBase64Url(node_crypto_1.default.createHash('sha256').update(verifier).digest());
    const state = toBase64Url(node_crypto_1.default.randomBytes(24));
    const nonce = toBase64Url(node_crypto_1.default.randomBytes(24));
    return { verifier, challenge, state, nonce };
}
function buildGoogleAuthUrl(params) {
    const authUrl = new node_url_1.URL('https://accounts.google.com/o/oauth2/v2/auth');
    authUrl.searchParams.set('client_id', params.clientId);
    authUrl.searchParams.set('redirect_uri', params.redirectUri);
    authUrl.searchParams.set('response_type', 'code');
    authUrl.searchParams.set('scope', 'openid email profile');
    authUrl.searchParams.set('code_challenge', params.codeChallenge);
    authUrl.searchParams.set('code_challenge_method', 'S256');
    authUrl.searchParams.set('state', params.state);
    authUrl.searchParams.set('nonce', params.nonce);
    authUrl.searchParams.set('prompt', 'select_account');
    return authUrl.toString();
}
async function signInWithGooglePkce(params) {
    const clientId = params.clientId.trim();
    if (!clientId) {
        throw new Error('Google Desktop Sign-In is not configured (missing GOOGLE_DESKTOP_CLIENT_ID). Use Guest Catalog browsing or configure a Google Desktop OAuth client.');
    }
    const pkce = generatePkcePair();
    const timeoutMs = params.timeoutMs ?? 180_000;
    return new Promise((resolve, reject) => {
        let settled = false;
        let timer = null;
        const finish = (fn) => {
            if (settled)
                return;
            settled = true;
            if (timer)
                clearTimeout(timer);
            server.close();
            fn();
        };
        const server = node_http_1.default.createServer(async (req, res) => {
            const reqUrl = new node_url_1.URL(req.url || '/', 'http://127.0.0.1');
            if (reqUrl.pathname !== '/oauth2/callback') {
                res.statusCode = 404;
                res.end('Not found');
                return;
            }
            const returnedError = reqUrl.searchParams.get('error');
            if (returnedError) {
                res.setHeader('Content-Type', 'text/html; charset=utf-8');
                res.statusCode = 400;
                res.end(renderCallbackHtml(false, 'Google sign-in was cancelled or denied. You can return to AmarStudy.'));
                finish(() => reject(new Error(`Google Sign-In failed: ${returnedError}`)));
                return;
            }
            const code = reqUrl.searchParams.get('code')?.trim() || '';
            const returnedState = reqUrl.searchParams.get('state')?.trim() || '';
            if (!code || returnedState !== pkce.state) {
                res.setHeader('Content-Type', 'text/html; charset=utf-8');
                res.statusCode = 400;
                res.end(renderCallbackHtml(false, 'Invalid OAuth callback state. Please try signing in again from AmarStudy.'));
                finish(() => reject(new Error('OAuth state verification failed.')));
                return;
            }
            try {
                const address = server.address();
                const port = typeof address === 'object' && address ? address.port : 0;
                const redirectUri = `http://127.0.0.1:${port}/oauth2/callback`;
                const idToken = await exchangeCodeForIdToken({
                    clientId,
                    clientSecret: params.clientSecret,
                    code,
                    codeVerifier: pkce.verifier,
                    redirectUri,
                    expectedNonce: pkce.nonce
                });
                res.setHeader('Content-Type', 'text/html; charset=utf-8');
                res.statusCode = 200;
                res.end(renderCallbackHtml(true, 'Signed in to AmarStudy! You can close this tab and return to the app.'));
                finish(() => resolve({ idToken }));
            }
            catch (err) {
                res.setHeader('Content-Type', 'text/html; charset=utf-8');
                res.statusCode = 500;
                res.end(renderCallbackHtml(false, 'Could not complete Google Sign-In. Please return to AmarStudy and retry.'));
                finish(() => reject(err instanceof Error ? err : new Error(String(err))));
            }
        });
        server.on('error', (err) => {
            finish(() => reject(err));
        });
        server.listen(0, '127.0.0.1', async () => {
            const address = server.address();
            if (!address || typeof address !== 'object') {
                finish(() => reject(new Error('Failed to start OAuth loopback listener.')));
                return;
            }
            const redirectUri = `http://127.0.0.1:${address.port}/oauth2/callback`;
            const authUrl = buildGoogleAuthUrl({
                clientId,
                redirectUri,
                codeChallenge: pkce.challenge,
                state: pkce.state,
                nonce: pkce.nonce
            });
            timer = setTimeout(() => {
                finish(() => reject(new Error('Google Sign-In timed out waiting for browser authorization.')));
            }, timeoutMs);
            try {
                await params.openExternalUrl(authUrl);
            }
            catch (err) {
                finish(() => reject(err instanceof Error ? err : new Error(String(err))));
            }
        });
    });
}
async function exchangeCodeForIdToken(params) {
    const form = new URLSearchParams();
    form.set('client_id', params.clientId);
    if (params.clientSecret?.trim()) {
        form.set('client_secret', params.clientSecret.trim());
    }
    form.set('code', params.code);
    form.set('code_verifier', params.codeVerifier);
    form.set('grant_type', 'authorization_code');
    form.set('redirect_uri', params.redirectUri);
    const response = await fetch('https://oauth2.googleapis.com/token', {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: form.toString()
    });
    const data = (await response.json());
    if (!response.ok || !data.id_token) {
        throw new Error(data.error_description || data.error || `Google token exchange failed (HTTP ${response.status}).`);
    }
    // Verify nonce claim in the returned ID token matches the PKCE session nonce
    if (params.expectedNonce) {
        const parts = data.id_token.split('.');
        if (parts.length === 3) {
            try {
                const padded = parts[1].replace(/-/g, '+').replace(/_/g, '/');
                const payload = JSON.parse(Buffer.from(padded, 'base64').toString('utf8'));
                if (payload.nonce && payload.nonce !== params.expectedNonce) {
                    throw new Error('Google ID token nonce mismatch.');
                }
            }
            catch (e) {
                if (e instanceof Error && e.message.includes('nonce'))
                    throw e;
            }
        }
    }
    return data.id_token;
}
function renderCallbackHtml(success, message) {
    const title = success ? 'AmarStudy Sign-In Complete' : 'AmarStudy Sign-In Notice';
    const accent = success ? '#ea580c' : '#dc2626';
    const safeMsg = message
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;');
    return `<!doctype html><html><head><meta charset="utf-8"><title>${title}</title>
<style>body{font-family:system-ui,-apple-system,sans-serif;background:#faf8f5;color:#1c1613;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0}
.card{max-width:440px;background:#fff;border:1px solid #e8dfd6;border-radius:18px;padding:28px;text-align:center;box-shadow:0 12px 30px rgba(0,0,0,0.06)}
.badge{display:inline-block;padding:6px 12px;border-radius:999px;background:${accent};color:#fff;font-weight:700;font-size:13px;margin-bottom:14px}
h1{font-size:20px;margin:0 0 10px}p{font-size:14px;color:#5e534c;line-height:1.5;margin:0}</style></head>
<body><div class="card"><div class="badge">AmarStudy Desktop</div><h1>${title}</h1><p>${safeMsg}</p></div></body></html>`;
}
function toBase64Url(buf) {
    return buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}
