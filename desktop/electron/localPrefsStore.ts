import fs from 'node:fs';
import path from 'node:path';
import type { CatalogStructure, UserPreferences, WatchProgress } from './types';

interface StoredLocalState {
  preferences: UserPreferences;
  favoriteCourseIdsByAccount: Record<string, number[]>;
  watchProgressByAccount: Record<string, WatchProgress[]>;
  cachedCatalog: CatalogStructure | null;
}

const DEFAULT_STATE: StoredLocalState = {
  preferences: {
    themeMode: 'system',
    language: 'en'
  },
  favoriteCourseIdsByAccount: {},
  watchProgressByAccount: {},
  cachedCatalog: null
};

/**
 * Stores strictly non-secret UI preferences, local course favorites, public catalog cache, and watch progress history.
 * Session bearer tokens and offline media keys are NEVER stored here (always OS-encrypted in SecureKeyStore).
 */
export class LocalPrefsStore {
  private readonly filePath: string;
  private state: StoredLocalState;

  constructor(baseDir: string) {
    fs.mkdirSync(baseDir, { recursive: true });
    this.filePath = path.join(baseDir, 'amarstudy_prefs_v1.json');
    this.state = this.load();
  }

  getPreferences(): UserPreferences {
    return { ...this.state.preferences };
  }

  updatePreferences(patch: Partial<UserPreferences>): UserPreferences {
    this.state.preferences = {
      ...this.state.preferences,
      ...patch
    };
    this.save();
    return this.getPreferences();
  }

  getCachedCatalogStructure(): CatalogStructure | null {
    if (!this.state.cachedCatalog) return null;
    return {
      ...this.state.cachedCatalog,
      isFromOfflineCache: true
    };
  }

  saveCachedCatalogStructure(catalog: CatalogStructure): void {
    this.state.cachedCatalog = {
      providers: catalog.providers,
      unassignedCourses: catalog.unassignedCourses,
      isFromOfflineCache: false
    };
    this.save();
  }

  getFavoriteCourseIds(accountKey: string): number[] {
    return [...(this.state.favoriteCourseIdsByAccount[accountKey] ?? [])];
  }

  toggleFavoriteCourse(accountKey: string, courseId: number): number[] {
    const existing = new Set(this.state.favoriteCourseIdsByAccount[accountKey] ?? []);
    if (existing.has(courseId)) {
      existing.delete(courseId);
    } else {
      existing.add(courseId);
    }
    const updated = Array.from(existing);
    this.state.favoriteCourseIdsByAccount[accountKey] = updated;
    this.save();
    return updated;
  }

  getWatchProgress(accountKey: string): WatchProgress[] {
    return [...(this.state.watchProgressByAccount[accountKey] ?? [])].sort(
      (a, b) => b.updatedAtMs - a.updatedAtMs
    );
  }

  upsertWatchProgress(accountKey: string, entry: WatchProgress): WatchProgress[] {
    const list = this.state.watchProgressByAccount[accountKey] ?? [];
    const idx = list.findIndex((item) =>
      entry.lessonId !== null
        ? item.lessonId === entry.lessonId
        : item.previewKey !== null && item.previewKey === entry.previewKey
    );
    const updatedList = [...list];
    if (idx >= 0) {
      updatedList[idx] = entry;
    } else {
      updatedList.unshift(entry);
    }
    // Bound local watch history to 100 entries per account
    this.state.watchProgressByAccount[accountKey] = updatedList
      .sort((a, b) => b.updatedAtMs - a.updatedAtMs)
      .slice(0, 100);
    this.save();
    return this.getWatchProgress(accountKey);
  }

  clearAccountWatchAndFavorites(accountKey: string): void {
    delete this.state.favoriteCourseIdsByAccount[accountKey];
    delete this.state.watchProgressByAccount[accountKey];
    this.save();
  }

  private load(): StoredLocalState {
    if (!fs.existsSync(this.filePath)) {
      return structuredClone(DEFAULT_STATE);
    }
    try {
      const parsed = JSON.parse(fs.readFileSync(this.filePath, 'utf8')) as Partial<StoredLocalState>;
      return {
        preferences: {
          themeMode: parsed.preferences?.themeMode ?? 'system',
          language: parsed.preferences?.language ?? 'en'
        },
        favoriteCourseIdsByAccount: parsed.favoriteCourseIdsByAccount ?? {},
        watchProgressByAccount: parsed.watchProgressByAccount ?? {},
        cachedCatalog: parsed.cachedCatalog ?? null
      };
    } catch {
      return structuredClone(DEFAULT_STATE);
    }
  }

  private save(): void {
    const tmp = `${this.filePath}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(this.state), { encoding: 'utf8', mode: 0o600 });
    fs.renameSync(tmp, this.filePath);
  }
}
