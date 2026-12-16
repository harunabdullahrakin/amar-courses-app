"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.filterPublishedTree = filterPublishedTree;
exports.buildLegacyChapterTree = buildLegacyChapterTree;
exports.resolveSubjectTree = resolveSubjectTree;
exports.resolveCourseDirectTree = resolveCourseDirectTree;
exports.countTreeLessons = countTreeLessons;
exports.countTreeGroups = countTreeGroups;
exports.resolveSubjectLessonCount = resolveSubjectLessonCount;
function filterPublishedTree(nodes, includeUnpublished = false) {
    if (includeUnpublished)
        return nodes;
    const result = [];
    for (const node of nodes) {
        if (node.kind === 'folder') {
            if (!node.published)
                continue;
            const hadChildren = node.children.length > 0;
            const filteredChildren = filterPublishedTree(node.children, includeUnpublished);
            if (!hadChildren || filteredChildren.length > 0) {
                result.push({
                    ...node,
                    children: filteredChildren
                });
            }
        }
        else if (node.published) {
            result.push(node);
        }
    }
    return result;
}
function createFolderBuilder(title, path) {
    return {
        title,
        path,
        entries: [],
        foldersByTitle: new Map()
    };
}
function finalizeFolderBuilder(builder) {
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
function buildLegacyChapterTree(chapters, includeUnpublished = false) {
    const visibleChapters = includeUnpublished
        ? chapters
        : chapters.filter((c) => c.published !== false);
    const root = createFolderBuilder('', []);
    for (const chapter of visibleChapters) {
        const rawPath = chapter.sectionPath && chapter.sectionPath.length > 0
            ? chapter.sectionPath
            : chapter.sectionTitle?.trim()
                ? [chapter.sectionTitle.trim()]
                : [];
        let current = root;
        const accumulated = [];
        for (const rawSegment of rawPath) {
            const segment = rawSegment.trim();
            if (!segment)
                continue;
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
function resolveSubjectTree(subject, includeUnpublished = false) {
    if (subject.hasOutline || subject.outline !== undefined) {
        return filterPublishedTree(subject.outline ?? [], includeUnpublished);
    }
    return buildLegacyChapterTree(subject.chapters ?? [], includeUnpublished);
}
function resolveCourseDirectTree(structure, includeUnpublished = false) {
    if (structure.hasDirectOutline || structure.directOutline !== undefined) {
        return filterPublishedTree(structure.directOutline ?? [], includeUnpublished);
    }
    return buildLegacyChapterTree(structure.directChapters ?? [], includeUnpublished);
}
function countTreeLessons(nodes, includeUnpublished = false) {
    let total = 0;
    for (const node of nodes) {
        if (node.kind === 'folder') {
            if (includeUnpublished || node.published) {
                total += countTreeLessons(node.children, includeUnpublished);
            }
        }
        else if (includeUnpublished || node.published) {
            total += Math.max(0, node.lessonCount ?? 0);
        }
    }
    return total;
}
function countTreeGroups(nodes, includeUnpublished = false) {
    let total = 0;
    for (const node of nodes) {
        if (node.kind === 'folder') {
            if (includeUnpublished || node.published) {
                total += countTreeGroups(node.children, includeUnpublished);
            }
        }
        else if (includeUnpublished || node.published) {
            total += 1;
        }
    }
    return total;
}
function resolveSubjectLessonCount(subject) {
    if (subject.lessonCount !== null && subject.lessonCount !== undefined) {
        return subject.lessonCount;
    }
    return countTreeLessons(resolveSubjectTree(subject, false), false);
}
