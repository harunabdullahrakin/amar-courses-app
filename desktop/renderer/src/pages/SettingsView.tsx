import { Activity, Download, LogOut, RefreshCw, ShieldCheck } from 'lucide-react';
import React, { useState } from 'react';
import type {
  AppLanguage,
  AppThemeMode,
  DesktopConfigSummary,
  GitHubUpdateInfo,
  ServerHealthStatus,
  User,
  UserPreferences
} from '../../../electron/types';
import { getBridge } from '../bridge';
import type { DesktopStrings } from '../i18n/strings';

interface SettingsViewProps {
  strings: DesktopStrings;
  user: User | null;
  config: DesktopConfigSummary | null;
  prefs: UserPreferences;
  healthStatus: ServerHealthStatus | null;
  updateInfo: GitHubUpdateInfo | null;
  onChangeTheme: (mode: AppThemeMode) => void;
  onChangeLanguage: (lang: AppLanguage) => void;
  onCheckHealth: () => Promise<void>;
  onCheckUpdates: () => Promise<void>;
  onRefreshProfile: () => Promise<void>;
  onLogout: () => Promise<void>;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  strings,
  user,
  config,
  prefs,
  healthStatus,
  updateInfo,
  onChangeTheme,
  onChangeLanguage,
  onCheckHealth,
  onCheckUpdates,
  onRefreshProfile,
  onLogout
}) => {
  const [checkingHealth, setCheckingHealth] = useState(false);
  const [checkingUpdate, setCheckingUpdate] = useState(false);
  const [confirmLogout, setConfirmLogout] = useState(false);

  return (
    <div className="page-container">
      <h1 style={{ margin: 0, fontSize: 24 }}>{strings.settingsTitle}</h1>

      <div className="card" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <div>
          <div style={{ fontWeight: 800, fontSize: 18 }}>{user ? user.name : 'Guest Student'}</div>
          <div style={{ fontSize: 13.5, color: 'var(--text-muted)' }}>
            {user ? `${user.email} • Role: ${user.role}` : 'Browse-only guest mode'}
          </div>
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          {user && (
            <button type="button" className="btn btn-outline" onClick={() => void onRefreshProfile()}>
              <RefreshCw size={15} /> Refresh Profile
            </button>
          )}
          <button
            type="button"
            className="btn btn-danger"
            onClick={() => (user ? setConfirmLogout(true) : void onLogout())}
          >
            <LogOut size={15} /> {user ? strings.logoutLabel : 'Exit Guest Mode'}
          </button>
        </div>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: 16 }}>
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontWeight: 700 }}>{strings.themeLabel}</div>
          <div className="chip-row">
            {(['system', 'light', 'dark'] as AppThemeMode[]).map((mode) => (
              <button
                key={mode}
                type="button"
                className={`chip ${prefs.themeMode === mode ? 'selected' : ''}`}
                onClick={() => onChangeTheme(mode)}
              >
                {mode === 'system' ? 'System' : mode === 'light' ? 'Light' : 'Dark'}
              </button>
            ))}
          </div>
        </div>

        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontWeight: 700 }}>{strings.languageLabel}</div>
          <div className="chip-row">
            <button
              type="button"
              className={`chip ${prefs.language === 'en' ? 'selected' : ''}`}
              onClick={() => onChangeLanguage('en')}
            >
              English
            </button>
            <button
              type="button"
              className={`chip ${prefs.language === 'bn' ? 'selected' : ''}`}
              onClick={() => onChangeLanguage('bn')}
            >
              বাংলা
            </button>
          </div>
        </div>
      </div>

      <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
          <div>
            <div style={{ fontWeight: 700 }}>{strings.serverHealthLabel}</div>
            <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
              {config?.workerBaseUrl} • Media: {config?.mediaBaseUrl}
            </div>
          </div>
          <button
            type="button"
            className="btn btn-outline"
            disabled={checkingHealth}
            onClick={async () => {
              setCheckingHealth(true);
              try {
                await onCheckHealth();
              } finally {
                setCheckingHealth(false);
              }
            }}
          >
            <Activity size={15} /> {checkingHealth ? 'Checking...' : strings.checkHealth}
          </button>
        </div>

        {healthStatus && (
          <div className="card-subtle" style={{ display: 'flex', gap: 10, alignItems: 'center' }}>
            <span className={`pill ${healthStatus.online ? 'pill-success' : 'pill-danger'}`}>
              {healthStatus.online ? 'Online' : 'Offline'}
            </span>
            <span style={{ fontSize: 13.5 }}>
              {healthStatus.message}
              {healthStatus.latencyMs !== null ? ` (${healthStatus.latencyMs} ms)` : ''}
            </span>
          </div>
        )}
      </div>

      <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
          <div>
            <div style={{ fontWeight: 700 }}>{strings.updatesLabel}</div>
            <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
              Current Version: {config?.appVersion ?? '1.0.0'} • Platform: {config?.platform}
            </div>
          </div>
          <button
            type="button"
            className="btn btn-outline"
            disabled={checkingUpdate}
            onClick={async () => {
              setCheckingUpdate(true);
              try {
                await onCheckUpdates();
              } finally {
                setCheckingUpdate(false);
              }
            }}
          >
            <RefreshCw size={15} /> {checkingUpdate ? 'Checking...' : strings.checkUpdates}
          </button>
        </div>

        {updateInfo && (
          <div className="card-subtle" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
            <div>
              <div style={{ fontWeight: 700 }}>
                {updateInfo.hasUpdate
                  ? `Update Available: v${updateInfo.latestVersion}`
                  : `Up to date (latest: v${updateInfo.latestVersion})`}
              </div>
              {updateInfo.notes && (
                <div style={{ fontSize: 13, color: 'var(--text-muted)', marginTop: 4 }}>
                  {updateInfo.notes.slice(0, 180)}
                </div>
              )}
            </div>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => void getBridge().openExternalReleaseUrl(updateInfo.installerUrl || updateInfo.releaseUrl)}
            >
              <Download size={15} /> {updateInfo.installerName ? `Download ${updateInfo.installerName}` : 'Open Release'}
            </button>
          </div>
        )}
      </div>

      <div className="card-subtle" style={{ display: 'flex', alignItems: 'center', gap: 10, fontSize: 13 }}>
        <ShieldCheck size={17} color="var(--secondary)" />
        <span>
          OS Keyring Backend: <strong>{config?.secureStorage.backend ?? 'unknown'}</strong>{' '}
          {config?.secureStorage.available ? '(Active)' : `(${config?.secureStorage.reason ?? 'Unavailable'})`}
        </span>
      </div>

      {confirmLogout && (
        <div className="modal-backdrop" onClick={() => setConfirmLogout(false)}>
          <div className="modal-panel" style={{ maxWidth: 460 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>Sign Out &amp; Clear Offline Videos</h3>
            <p style={{ color: 'var(--text-muted)', lineHeight: 1.6 }}>{strings.logoutConfirm}</p>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
              <button type="button" className="btn btn-outline" onClick={() => setConfirmLogout(false)}>
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-danger"
                onClick={async () => {
                  setConfirmLogout(false);
                  await onLogout();
                }}
              >
                {strings.logoutLabel}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
