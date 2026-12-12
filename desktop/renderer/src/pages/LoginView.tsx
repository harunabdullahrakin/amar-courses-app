import { AlertCircle, ArrowRight, Globe, LogIn, ShieldCheck } from 'lucide-react';
import React from 'react';
import type { DesktopConfigSummary } from '../../../electron/types';
import type { DesktopStrings } from '../i18n/strings';

interface LoginViewProps {
  strings: DesktopStrings;
  config: DesktopConfigSummary | null;
  busy: boolean;
  errorMessage: string | null;
  onGoogleSignIn: () => void;
  onGuestBrowse: () => void;
}

export const LoginView: React.FC<LoginViewProps> = ({
  strings,
  config,
  busy,
  errorMessage,
  onGoogleSignIn,
  onGuestBrowse
}) => {
  return (
    <div
      style={{
        minHeight: '100vh',
        display: 'grid',
        placeItems: 'center',
        padding: '24px',
        background: 'var(--bg)'
      }}
    >
      <div
        className="card"
        style={{
          width: 'min(920px, 100%)',
          padding: 0,
          overflow: 'hidden',
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(320px, 1fr))'
        }}
      >
        <div
          style={{
            position: 'relative',
            minHeight: '320px',
            background: 'linear-gradient(155deg, #c2410c, #ea580c 52%, #0f766e)',
            color: '#fff',
            padding: '32px',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between'
          }}
        >
          <img
            src="./assets/banner.jpg"
            alt="AmarStudy"
            style={{
              position: 'absolute',
              inset: 0,
              width: '100%',
              height: '100%',
              objectFit: 'cover',
              opacity: 0.22
            }}
          />
          <div style={{ position: 'relative', zIndex: 1, display: 'flex', alignItems: 'center', gap: 12 }}>
            <img
              src="./assets/logo.png"
              alt="AmarStudy Logo"
              style={{ width: 48, height: 48, borderRadius: 12, background: '#fff' }}
            />
            <div>
              <div style={{ fontWeight: 800, fontSize: 22 }}>{strings.appName}</div>
              <div style={{ fontSize: 12.5, opacity: 0.9 }}>Desktop Edition • Windows &amp; Linux</div>
            </div>
          </div>

          <div style={{ position: 'relative', zIndex: 1 }}>
            <h1 style={{ fontSize: 28, lineHeight: 1.2, margin: '0 0 10px' }}>
              Study Focused. Watch Online or Encrypted Offline.
            </h1>
            <p style={{ margin: 0, fontSize: 14, opacity: 0.92, lineHeight: 1.55 }}>{strings.tagline}</p>
          </div>
        </div>

        <div
          style={{
            padding: '34px 32px',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'center',
            gap: 16
          }}
        >
          <div>
            <span className="pill pill-primary">
              <ShieldCheck size={14} /> {config?.isStaging ? 'Staging Worker Connected' : 'Production Worker'}
            </span>
            <h2 style={{ margin: '12px 0 6px', fontSize: 22 }}>Welcome back</h2>
            <p style={{ margin: 0, color: 'var(--text-muted)', fontSize: 14, lineHeight: 1.5 }}>
              Sign in with your Google student account in your default browser to unlock enrolled courses, cloud
              bookmarks, MCQ banks, and encrypted offline videos.
            </p>
          </div>

          {errorMessage && (
            <div
              className="card-subtle"
              style={{
                display: 'flex',
                alignItems: 'flex-start',
                gap: 10,
                borderColor: 'var(--danger)',
                background: 'var(--danger-soft)',
                color: 'var(--danger)',
                fontSize: 13.5
              }}
            >
              <AlertCircle size={18} style={{ flexShrink: 0, marginTop: 1 }} />
              <span>{errorMessage}</span>
            </div>
          )}

          {config && !config.oauthConfigured && (
            <div
              className="card-subtle"
              style={{
                fontSize: 13,
                color: 'var(--warning)',
                background: 'var(--warning-soft)',
                borderColor: 'rgba(180, 83, 9, 0.3)'
              }}
            >
              Note: <code>GOOGLE_DESKTOP_CLIENT_ID</code> is not set in this build. You can still browse the public
              course catalog and MCQ metadata as a guest, or configure the desktop OAuth client ID to sign in.
            </div>
          )}

          <button
            type="button"
            className="btn btn-primary"
            disabled={busy}
            onClick={onGoogleSignIn}
            style={{ width: '100%', minHeight: 46, fontSize: 15 }}
          >
            <LogIn size={18} />
            {busy ? 'Opening browser for Google Sign-In...' : strings.signInWithGoogle}
          </button>

          <button
            type="button"
            className="btn btn-outline"
            disabled={busy}
            onClick={onGuestBrowse}
            style={{ width: '100%', minHeight: 44 }}
          >
            <Globe size={17} />
            {strings.continueAsGuest}
            <ArrowRight size={16} />
          </button>

          {config && !config.secureStorage.available && (
            <div style={{ fontSize: 12.5, color: 'var(--text-muted)', lineHeight: 1.45 }}>
              OS Keyring Notice: {config.secureStorage.reason}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
