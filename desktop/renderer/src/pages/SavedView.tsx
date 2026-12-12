import { Bookmark, BookOpen, Heart, Trash2 } from 'lucide-react';
import React, { useState } from 'react';
import type { Course, LessonBookmark } from '../../../electron/types';
import type { DesktopStrings } from '../i18n/strings';

interface SavedViewProps {
  strings: DesktopStrings;
  bookmarks: LessonBookmark[];
  favoriteCourses: Course[];
  onRemoveBookmark: (lessonId: number) => void;
  onToggleFavoriteCourse: (courseId: number) => void;
  onOpenCourse: (courseId: number) => void;
  onPlayBookmarkedLesson: (bookmark: LessonBookmark) => void;
}

export const SavedView: React.FC<SavedViewProps> = ({
  strings,
  bookmarks,
  favoriteCourses,
  onRemoveBookmark,
  onToggleFavoriteCourse,
  onOpenCourse,
  onPlayBookmarkedLesson
}) => {
  const [tab, setTab] = useState<'bookmarks' | 'favorites'>('bookmarks');

  return (
    <div className="page-container">
      <h1 style={{ margin: 0, fontSize: 24 }}>{strings.navSaved}</h1>

      <div className="chip-row">
        <button
          type="button"
          className={`chip ${tab === 'bookmarks' ? 'selected' : ''}`}
          onClick={() => setTab('bookmarks')}
        >
          {strings.savedBookmarksTab} ({bookmarks.length})
        </button>
        <button
          type="button"
          className={`chip ${tab === 'favorites' ? 'selected' : ''}`}
          onClick={() => setTab('favorites')}
        >
          {strings.savedFavoritesTab} ({favoriteCourses.length})
        </button>
      </div>

      {tab === 'bookmarks' ? (
        bookmarks.length === 0 ? (
          <div className="card">No lesson bookmarks yet. Bookmark lessons while browsing a course or watching a video.</div>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {bookmarks.map((b) => (
              <div
                key={b.lessonId}
                className="card"
                style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}
              >
                <div>
                  <div style={{ fontSize: 12.5, fontWeight: 700, color: 'var(--primary)' }}>
                    {b.courseTitle || 'Bookmarked Lesson'}
                  </div>
                  <div style={{ fontWeight: 700, fontSize: 15.5 }}>{b.lessonTitle}</div>
                </div>
                <div style={{ display: 'flex', gap: 8 }}>
                  <button type="button" className="btn btn-primary" onClick={() => onPlayBookmarkedLesson(b)}>
                    <Bookmark size={15} /> Open Lesson
                  </button>
                  <button type="button" className="btn btn-outline" onClick={() => onRemoveBookmark(b.lessonId)}>
                    <Trash2 size={15} /> Remove
                  </button>
                </div>
              </div>
            ))}
          </div>
        )
      ) : favoriteCourses.length === 0 ? (
        <div className="card">No favorite courses yet. Tap Favorite on any course card or overview.</div>
      ) : (
        <div className="grid-cards">
          {favoriteCourses.map((course) => (
            <div key={course.id} className="course-card">
              {course.thumbnailUrl && <img src={course.thumbnailUrl} alt={course.title} className="course-thumb" />}
              <div style={{ padding: 16, display: 'flex', flexDirection: 'column', gap: 8, flex: 1 }}>
                <div style={{ fontWeight: 700, fontSize: 16 }}>{course.title}</div>
                <div style={{ display: 'flex', gap: 8, marginTop: 'auto' }}>
                  <button type="button" className="btn btn-primary" style={{ flex: 1 }} onClick={() => onOpenCourse(course.id)}>
                    <BookOpen size={15} /> {strings.openCourse}
                  </button>
                  <button
                    type="button"
                    className="btn btn-outline"
                    aria-label="Remove favorite"
                    onClick={() => onToggleFavoriteCourse(course.id)}
                  >
                    <Heart size={16} fill="currentColor" color="var(--primary)" />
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
