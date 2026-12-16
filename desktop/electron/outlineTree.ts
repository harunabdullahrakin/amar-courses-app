import type {
  Chapter,
  CourseStructure,
  Subject,
  SubjectTreeNode
} from './types';

export function filterPublishedTree(
  nodes: SubjectTreeNode[],
  includeUnpublished = false
): SubjectTreeNode[] {
  if (includeUnpublished) return nodes;
  const result: SubjectTreeNode[] = [];
  for (const node of nodes) {
    if (node.kind === 'folder') {
      if (!node.published) continue;
      const hadChildren = node.children.length > 0;
      const filteredChildren = filterPublishedTree(node.children, includeUnpublished);
      if (!hadChildren || filteredChildren.length > 0) {
        result.push({
          ...node,
          children: filteredChildren
        });
      }
    } else if (node.published) {
      result.push(node);
    }
  }
  return result;
}

interface MutableFolderBuilder {
  title: string;
  path: string[];
  entries: Array<
    | { kind: 'folder'; title: string; ref: MutableFolderBuilder }
    | { kind: 'chapter'; chapter: Chapter }
  >;
  foldersByTitle: Map<string, MutableFolderBuilder>;
}

function createFolderBuilder(title: string, path: string[]): MutableFolderBuilder {
  return {
    title,
    path,
    entries: [],
    foldersByTitle: new Map()
  };
}

function finalizeFolderBuilder(builder: MutableFolderBuilder): SubjectTreeNode[] {
  return builder.entries.map((entry) => {
    if (entry.kind === 'chapter') {
      return {
        kind: 'chapter',
        id: entry.chapter.id,
        title: entry.chapter.title,
        description: entry.chapter.description,
        lessonCount: entry.chapter.lessonCount,
        published: entry.chapter.published !== false
      };
    }
    return {
      kind: 'folder',
      title: entry.ref.title,
      path: entry.ref.path,
      published: true,
      children: finalizeFolderBuilder(entry.ref)
    };
  });
}

/**
 * Compatibility fallback ONLY when `outline` is absent from API payloads.
 * Preserves exact chapter order using `sectionPath` or `sectionTitle`.
 */
export function buildLegacyChapterTree(
  chapters: Chapter[],
  includeUnpublished = false
): SubjectTreeNode[] {
  const visibleChapters = includeUnpublished
    ? chapters
    : chapters.filter((c) => c.published !== false);
  const root = createFolderBuilder('', []);

  for (const chapter of visibleChapters) {
    const rawPath =
      chapter.sectionPath && chapter.sectionPath.length > 0
        ? chapter.sectionPath
        : chapter.sectionTitle?.trim()
          ? [chapter.sectionTitle.trim()]
          : [];
    let current = root;
    const accumulated: string[] = [];
    for (const rawSegment of rawPath) {
      const segment = rawSegment.trim();
      if (!segment) continue;
      accumulated.push(segment);
      let child = current.foldersByTitle.get(segment);
      if (!child) {
        child = createFolderBuilder(segment, [...accumulated]);
        current.foldersByTitle.set(segment, child);
        current.entries.push({ kind: 'folder', title: segment, ref: child });
      }
      current = child;
    }
    current.entries.push({ kind: 'chapter', chapter });
  }

  return finalizeFolderBuilder(root);
}

/**
 * Source of truth: uses `outline` whenever explicitly provided (including `[]`),
 * and falls back to `chapters` ONLY when `outline` is absent.
 */
export function resolveSubjectTree(
  subject: Subject,
  includeUnpublished = false
): SubjectTreeNode[] {
  if (subject.hasOutline || subject.outline !== undefined) {
    return filterPublishedTree(subject.outline ?? [], includeUnpublished);
  }
  return buildLegacyChapterTree(subject.chapters ?? [], includeUnpublished);
}

export function resolveCourseDirectTree(
  structure: CourseStructure,
  includeUnpublished = false
): SubjectTreeNode[] {
  if (structure.hasDirectOutline || structure.directOutline !== undefined) {
    return filterPublishedTree(structure.directOutline ?? [], includeUnpublished);
  }
  return buildLegacyChapterTree(structure.directChapters ?? [], includeUnpublished);
}

export function countTreeLessons(
  nodes: SubjectTreeNode[],
  includeUnpublished = false
): number {
  let total = 0;
  for (const node of nodes) {
    if (node.kind === 'folder') {
      if (includeUnpublished || node.published) {
        total += countTreeLessons(node.children, includeUnpublished);
      }
    } else if (includeUnpublished || node.published) {
      total += Math.max(0, node.lessonCount ?? 0);
    }
  }
  return total;
}

export function countTreeGroups(
  nodes: SubjectTreeNode[],
  includeUnpublished = false
): number {
  let total = 0;
  for (const node of nodes) {
    if (node.kind === 'folder') {
      if (includeUnpublished || node.published) {
        total += countTreeGroups(node.children, includeUnpublished);
      }
    } else if (includeUnpublished || node.published) {
      total += 1;
    }
  }
  return total;
}

export function resolveSubjectLessonCount(subject: Subject): number {
  if (subject.lessonCount !== null && subject.lessonCount !== undefined) {
    return subject.lessonCount;
  }
  return countTreeLessons(resolveSubjectTree(subject, false), false);
}
