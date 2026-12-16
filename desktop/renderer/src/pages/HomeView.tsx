import { BookOpen, ClipboardCheck, HardDriveDownload, Play, RefreshCw, Search, Sparkles, WifiOff } from 'lucide-react';
import React from 'react';
import type { AppLanguage, Course, EnrolledCourse, ProviderCategory, User, WatchProgress } from '../../../electron/types';
import type { DesktopStrings } from '../i18n/strings';
import { UNASSIGNED_PROVIDER_SLUG } from './CatalogView';
import { formatCoursePrice, formatDurationMs, isEnrollmentExpired } from './utils';

interface HomeViewProps {
  strings: DesktopStrings;
  language?: AppLanguage;
  user: User | null;
  searchQuery: string;
  onSearchChange: (q: string) => void;
  providers: ProviderCategory[];
  unassignedCourses: Course[];
  isOfflineCatalog: boolean;
  enrolledCourses: EnrolledCourse[];
  publicCourses: Course[];
  continueWatching: WatchProgress[];
  loading: boolean;
  onRefreshCatalog: () => void;
  onOpenCourse: (courseId: number) => void;
  onOpenProvider: (slug: string) => void;
  onResumeWatch: (item: WatchProgress) => void;
  onNavigateTab: (tab: 'catalog' | 'mcq' | 'downloads' | 'tutor') => void;
}

export const HomeView: React.FC<HomeViewProps> = ({
  strings,
  language = 'en',
  user,
  searchQuery,
  onSearchChange,
  providers,
  unassignedCourses,
  isOfflineCatalog,
  enrolledCourses,
  publicCourses,
  continueWatching,
  loading,
  onRefreshCatalog,
  onOpenCourse,
  onOpenProvider,
  onResumeWatch,
  onNavigateTab
}) => {
  const q = searchQuery.trim().toLowerCase();
  const filteredPublic = q
    ? publicCourses.filter(
        (c) => c.title.toLowerCase().includes(q) || c.description.toLowerCase().includes(q)
      )
    : publicCourses;
  const filteredProviders = q
    ? providers.filter((p) => p.name.toLowerCase().includes(q) || p.description.toLowerCase().includes(q))
    : providers;

  return (
    <div className="page-container">
      <div className="hero-banner">
        <img src="./assets/banner.jpg" alt="AmarStudy Banner" />
        <div className="hero-banner-content">
          <div style={{ fontSize: 13, fontWeight: 700, opacity: 0.9, marginBottom: 4 }}>
            {user ? `Welcome back, ${user.name}` : 'AmarStudy Public Catalog'}
          </div>
          <h1 style={{ margin: '0 0 8px', fontSize: 28, lineHeight: 1.2 }}>{strings.appName} Learning Desk</h1>
          <p style={{ margin: 0, maxWidth: 680, opacity: 0.92, fontSize: 14 }}>{strings.tagline}</p>
        </div>
      </div>

      {isOfflineCatalog && (
        <div
          className="card"
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            gap: 12,
            borderColor: 'var(--warning)'
          }}
        >
          <span style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13.5, fontWeight: 600 }}>
            <WifiOff size={16} /> {strings.offlineCatalogNotice}
          </span>
          <button type="button" className="btn btn-outline" disabled={loading} onClick={onRefreshCatalog}>
            <RefreshCw size={14} /> {strings.refreshLabel}
          </button>
        </div>
      )}

      <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap', alignItems: 'center' }}>
        <div style={{ position: 'relative', flex: '1 1 320px' }}>
          <Search
            size={16}
            style={{ position: 'absolute', left: 13, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }}
          />
          <input
            className="input"
            style={{ paddingLeft: 38 }}
            placeholder={strings.searchPlaceholder}
            value={searchQuery}
            onChange={(e) => onSearchChange(e.target.value)}
          />
        </div>
        <button type="button" className="btn btn-outline" disabled={loading} onClick={onRefreshCatalog}>
          <RefreshCw size={15} /> {strings.refreshLabel}
        </button>
        <button type="button" className="btn btn-outline" onClick={() => onNavigateTab('mcq')}>
          <ClipboardCheck size={16} /> {strings.navMcq}
        </button>
        <button type="button" className="btn btn-outline" onClick={() => onNavigateTab('downloads')}>
          <HardDriveDownload size={16} /> {strings.navDownloads}
        </button>
        <button type="button" className="btn btn-secondary" onClick={() => onNavigateTab('tutor')}>
          <Sparkles size={16} /> {strings.navAiTutor}
        </button>
      </div>

      {continueWatching.length > 0 && (
        <section>
          <h2 style={{ margin: '0 0 12px', fontSize: 18 }}>{strings.continueWatching}</h2>
          <div className="grid-cards">
            {continueWatching.slice(0, 6).map((item) => {
              const pct =
                item.durationMs > 0 ? Math.min(100, Math.round((item.positionMs / item.durationMs) * 100)) : 0;
              return (
                <div key={`${item.lessonId ?? item.previewKey}`} className="card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  <div style={{ fontSize: 12, fontWeight: 700, color: 'var(--primary)' }}>
                    {item.courseTitle || 'Course Lesson'}
                  </div>
                  <div style={{ fontWeight: 700, fontSize: 15, lineHeight: 1.35 }}>{item.lessonTitle}</div>
                  <div className="progress-track">
                    <div className="progress-fill" style={{ width: `${pct}%` }} />
                  </div>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: 12.5, color: 'var(--text-muted)' }}>
                    <span>
                      {formatDurationMs(item.positionMs)} / {item.durationMs > 0 ? formatDurationMs(item.durationMs) : '--:--'}
                    </span>
                    <button type="button" className="btn btn-primary" onClick={() => onResumeWatch(item)}>
                      <Play size={14} /> Resume
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </section>
      )}

      {enrolledCourses.length > 0 && (
        <section>
          <h2 style={{ margin: '0 0 12px', fontSize: 18 }}>{strings.myCourses}</h2>
          <div className="grid-cards">
            {enrolledCourses.map((course) => {
              const expired = isEnrollmentExpired(course.expiresAt, course.isExpired);
              return (
                <div key={course.id} className="course-card">
                  {course.thumbnailUrl && (
                    <img src={course.thumbnailUrl} alt={course.title} className="course-thumb" />
                  )}
                  <div style={{ padding: 16, display: 'flex', flexDirection: 'column', gap: 8, flex: 1 }}>
                    <span className={`pill ${expired ? 'pill-warning' : 'pill-success'}`} style={{ alignSelf: 'flex-start' }}>
                      {expired ? strings.expiredBadge : 'Enrolled'}
                    </span>
                    <div style={{ fontWeight: 700, fontSize: 16 }}>{course.title}</div>
                    {course.description && (
                      <div style={{ fontSize: 13, color: 'var(--text-muted)', flex: 1 }}>
                        {course.description.slice(0, 110)}
                      </div>
                    )}
                    <button
                      type="button"
                      className="btn btn-primary"
                      style={{ marginTop: 6 }}
                      onClick={() => onOpenCourse(course.id)}
                    >
                      <BookOpen size={15} /> {strings.openCourse}
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </section>
      )}

      {(filteredProviders.length > 0 || unassignedCourses.length > 0) && (
        <section>
          <h2 style={{ margin: '0 0 12px', fontSize: 18 }}>{strings.categories}</h2>
          <div className="chip-row">
            {filteredProviders.map((provider) => {
              const label = (language === 'bn' && provider.banglaName) || provider.name;
              return (
                <button
                  key={provider.slug}
                  type="button"
                  className="chip"
                  onClick={() => onOpenProvider(provider.slug)}
                >
                  {label}
                  {provider.courseCount !== null ? ` (${provider.courseCount})` : ''}
                </button>
              );
            })}
            {unassignedCourses.length > 0 && (
              <button
                type="button"
                className="chip"
                onClick={() => onOpenProvider(UNASSIGNED_PROVIDER_SLUG)}
              >
                {strings.otherCoursesTitle} ({unassignedCourses.length})
              </button>
            )}
          </div>
        </section>
      )}

      <section>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
          <h2 style={{ margin: 0, fontSize: 18 }}>{strings.featuredCourses}</h2>
          <button type="button" className="btn btn-outline" onClick={() => onNavigateTab('catalog')}>
            {strings.allCourses}
          </button>
        </div>
        {loading && filteredPublic.length === 0 ? (
          <div className="card">Loading courses from AmarStudy...</div>
        ) : filteredPublic.length === 0 ? (
          <div className="card">No courses match your search.</div>
        ) : (
          <div className="grid-cards">
            {filteredPublic.slice(0, 8).map((course) => (
              <div key={course.id} className="course-card">
                {course.thumbnailUrl && (
                  <img src={course.thumbnailUrl} alt={course.title} className="course-thumb" />
                )}
                <div style={{ padding: 16, display: 'flex', flexDirection: 'column', gap: 8, flex: 1 }}>
                  <div style={{ fontWeight: 700, fontSize: 16 }}>{course.title}</div>
                  {course.description && (
                    <div style={{ fontSize: 13, color: 'var(--text-muted)', flex: 1 }}>
                      {course.description.slice(0, 110)}
                    </div>
                  )}
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: 6 }}>
                    <span className="pill">{formatCoursePrice(course.pricePaisa)}</span>
                    <button type="button" className="btn btn-primary" onClick={() => onOpenCourse(course.id)}>
                      {strings.openCourse}
                    </button>
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
};
