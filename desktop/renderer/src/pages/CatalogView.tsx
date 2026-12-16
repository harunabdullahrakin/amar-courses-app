import { BookOpen, RefreshCw, Search, WifiOff } from 'lucide-react';
import React from 'react';
import type { AppLanguage, Course, EnrolledCourse, ProviderCategory } from '../../../electron/types';
import type { DesktopStrings } from '../i18n/strings';
import { formatCoursePrice, isEnrollmentExpired } from './utils';

export const UNASSIGNED_PROVIDER_SLUG = '__unassigned__';

interface CatalogViewProps {
  mode: 'catalog' | 'my_courses';
  strings: DesktopStrings;
  language?: AppLanguage;
  providers: ProviderCategory[];
  unassignedCourses: Course[];
  isOfflineCatalog: boolean;
  loading: boolean;
  selectedProviderSlug: string | null;
  onSelectProvider: (slug: string | null) => void;
  onRefreshCatalog: () => void;
  publicCourses: Course[];
  providerCourses: Course[] | null;
  enrolledCourses: EnrolledCourse[];
  searchQuery: string;
  onSearchChange: (q: string) => void;
  onOpenCourse: (courseId: number) => void;
}

export const CatalogView: React.FC<CatalogViewProps> = ({
  mode,
  strings,
  language = 'en',
  providers,
  unassignedCourses,
  isOfflineCatalog,
  loading,
  selectedProviderSlug,
  onSelectProvider,
  onRefreshCatalog,
  publicCourses,
  providerCourses,
  enrolledCourses,
  searchQuery,
  onSearchChange,
  onOpenCourse
}) => {
  const q = searchQuery.trim().toLowerCase();

  if (mode === 'my_courses') {
    const list = q
      ? enrolledCourses.filter((c) => c.title.toLowerCase().includes(q) || c.description.toLowerCase().includes(q))
      : enrolledCourses;
    return (
      <div className="page-container">
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
          <h1 style={{ margin: 0, fontSize: 24 }}>{strings.myCourses}</h1>
          <button type="button" className="btn btn-outline" disabled={loading} onClick={onRefreshCatalog}>
            <RefreshCw size={15} /> {strings.refreshLabel}
          </button>
        </div>
        {list.length === 0 ? (
          <div className="card">
            You do not have any enrolled courses visible for this account yet. Explore the catalog to view courses.
          </div>
        ) : (
          <div className="grid-cards">
            {list.map((course) => {
              const expired = isEnrollmentExpired(course.expiresAt, course.isExpired);
              return (
                <div key={course.id} className="course-card">
                  {course.thumbnailUrl && (
                    <img src={course.thumbnailUrl} alt={course.title} className="course-thumb" />
                  )}
                  <div style={{ padding: 16, display: 'flex', flexDirection: 'column', gap: 8, flex: 1 }}>
                    <span className={`pill ${expired ? 'pill-warning' : 'pill-success'}`} style={{ alignSelf: 'flex-start' }}>
                      {expired ? strings.expiredBadge : 'Active Enrollment'}
                    </span>
                    <div style={{ fontWeight: 700, fontSize: 16 }}>{course.title}</div>
                    {course.description && (
                      <div style={{ fontSize: 13, color: 'var(--text-muted)', flex: 1 }}>
                        {course.description.slice(0, 120)}
                      </div>
                    )}
                    <button type="button" className="btn btn-primary" onClick={() => onOpenCourse(course.id)}>
                      <BookOpen size={15} /> {strings.openCourse}
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    );
  }

  const baseCourses = selectedProviderSlug ? providerCourses ?? [] : publicCourses;
  const filtered = q
    ? baseCourses.filter((c) => c.title.toLowerCase().includes(q) || c.description.toLowerCase().includes(q))
    : baseCourses;

  return (
    <div className="page-container">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <h1 style={{ margin: 0, fontSize: 24 }}>{strings.navCatalog}</h1>
        <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
          <div style={{ position: 'relative', width: 'min(360px, 100%)' }}>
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
        </div>
      </div>

      {isOfflineCatalog && (
        <div className="card" style={{ display: 'flex', alignItems: 'center', gap: 8, borderColor: 'var(--warning)' }}>
          <WifiOff size={16} />
          <span style={{ fontSize: 13.5, fontWeight: 600 }}>{strings.offlineCatalogNotice}</span>
        </div>
      )}

      {(providers.length > 0 || unassignedCourses.length > 0) && (
        <div className="chip-row">
          <button
            type="button"
            className={`chip ${selectedProviderSlug === null ? 'selected' : ''}`}
            onClick={() => onSelectProvider(null)}
          >
            All Categories
          </button>
          {providers.map((p) => {
            const label = (language === 'bn' && p.banglaName) || p.name;
            return (
              <button
                key={p.slug}
                type="button"
                className={`chip ${selectedProviderSlug === p.slug ? 'selected' : ''}`}
                onClick={() => onSelectProvider(p.slug)}
              >
                {label}
              </button>
            );
          })}
          {unassignedCourses.length > 0 && (
            <button
              type="button"
              className={`chip ${selectedProviderSlug === UNASSIGNED_PROVIDER_SLUG ? 'selected' : ''}`}
              onClick={() => onSelectProvider(UNASSIGNED_PROVIDER_SLUG)}
            >
              {strings.otherCoursesTitle}
            </button>
          )}
        </div>
      )}

      {filtered.length === 0 ? (
        <div className="card">No courses found in this category.</div>
      ) : (
        <div className="grid-cards">
          {filtered.map((course) => (
            <div key={course.id} className="course-card">
              {course.thumbnailUrl && (
                <img src={course.thumbnailUrl} alt={course.title} className="course-thumb" />
              )}
              <div style={{ padding: 16, display: 'flex', flexDirection: 'column', gap: 8, flex: 1 }}>
                <div style={{ fontWeight: 700, fontSize: 16 }}>{course.title}</div>
                {course.description && (
                  <div style={{ fontSize: 13, color: 'var(--text-muted)', flex: 1 }}>
                    {course.description.slice(0, 130)}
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
    </div>
  );
};
