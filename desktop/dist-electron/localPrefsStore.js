"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.LocalPrefsStore = void 0;
const node_fs_1 = __importDefault(require("node:fs"));
const node_path_1 = __importDefault(require("node:path"));
const DEFAULT_STATE = {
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
class LocalPrefsStore {
    filePath;
    state;
    constructor(baseDir) {
        node_fs_1.default.mkdirSync(baseDir, { recursive: true });
        this.filePath = node_path_1.default.join(baseDir, 'amarstudy_prefs_v1.json');
        this.state = this.load();
    }
    getPreferences() {
        return { ...this.state.preferences };
    }
    updatePreferences(patch) {
        this.state.preferences = {
            ...this.state.preferences,
            ...patch
        };
        this.save();
        return this.getPreferences();
    }
    getCachedCatalogStructure() {
        if (!this.state.cachedCatalog)
            return null;
        return {
            ...this.state.cachedCatalog,
            isFromOfflineCache: true
        };
    }
    saveCachedCatalogStructure(catalog) {
        this.state.cachedCatalog = {
            providers: catalog.providers,
            unassignedCourses: catalog.unassignedCourses,
            isFromOfflineCache: false
        };
        this.save();
    }
    getFavoriteCourseIds(accountKey) {
        return [...(this.state.favoriteCourseIdsByAccount[accountKey] ?? [])];
    }
    toggleFavoriteCourse(accountKey, courseId) {
        const existing = new Set(this.state.favoriteCourseIdsByAccount[accountKey] ?? []);
        if (existing.has(courseId)) {
            existing.delete(courseId);
        }
        else {
            existing.add(courseId);
        }
        const updated = Array.from(existing);
        this.state.favoriteCourseIdsByAccount[accountKey] = updated;
        this.save();
        return updated;
    }
    getWatchProgress(accountKey) {
        return [...(this.state.watchProgressByAccount[accountKey] ?? [])].sort((a, b) => b.updatedAtMs - a.updatedAtMs);
    }
    upsertWatchProgress(accountKey, entry) {
        const list = this.state.watchProgressByAccount[accountKey] ?? [];
        const idx = list.findIndex((item) => entry.lessonId !== null
            ? item.lessonId === entry.lessonId
            : item.previewKey !== null && item.previewKey === entry.previewKey);
        const updatedList = [...list];
        if (idx >= 0) {
            updatedList[idx] = entry;
        }
        else {
            updatedList.unshift(entry);
        }
        // Bound local watch history to 100 entries per account
        this.state.watchProgressByAccount[accountKey] = updatedList
            .sort((a, b) => b.updatedAtMs - a.updatedAtMs)
            .slice(0, 100);
        this.save();
        return this.getWatchProgress(accountKey);
    }
    clearAccountWatchAndFavorites(accountKey) {
        delete this.state.favoriteCourseIdsByAccount[accountKey];
        delete this.state.watchProgressByAccount[accountKey];
        this.save();
    }
    load() {
        if (!node_fs_1.default.existsSync(this.filePath)) {
            return structuredClone(DEFAULT_STATE);
        }
        try {
            const parsed = JSON.parse(node_fs_1.default.readFileSync(this.filePath, 'utf8'));
            return {
                preferences: {
                    themeMode: parsed.preferences?.themeMode ?? 'system',
                    language: parsed.preferences?.language ?? 'en'
                },
                favoriteCourseIdsByAccount: parsed.favoriteCourseIdsByAccount ?? {},
                watchProgressByAccount: parsed.watchProgressByAccount ?? {},
                cachedCatalog: parsed.cachedCatalog ?? null
            };
        }
        catch {
            return structuredClone(DEFAULT_STATE);
        }
    }
    save() {
        const tmp = `${this.filePath}.tmp`;
        node_fs_1.default.writeFileSync(tmp, JSON.stringify(this.state), { encoding: 'utf8', mode: 0o600 });
        node_fs_1.default.renameSync(tmp, this.filePath);
    }
}
exports.LocalPrefsStore = LocalPrefsStore;
