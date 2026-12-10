import { FolderSummary, MediaItem, SortOption } from '../types/media';

export const SYSTEM_FOLDER_PRIORITY = [
  'camera',
  'screenshots',
  'downloads',
  'whatsapp',
  'pictures',
  'instagram',
  'dcim',
];

export const CYBERPUNK_BADGE_PALETTE = [
  { bg: '#FACC15', text: '#09090B', border: '#EAB308' }, // Cyberpunk Yellow
  { bg: '#38BDF8', text: '#06142E', border: '#0EA5E9' }, // Light Blue
  { bg: '#22C55E', text: '#052E16', border: '#16A34A' }, // Cyberpunk Green
  { bg: '#EF4444', text: '#FFFFFF', border: '#DC2626' }, // Cyberpunk Red
  { bg: '#A855F7', text: '#FFFFFF', border: '#9333EA' }, // Electric Violet
  { bg: '#1D4ED8', text: '#FFFFFF', border: '#1E40AF' }, // Dark Blue
  { bg: '#EC4899', text: '#FFFFFF', border: '#DB2777' }, // Neon Pink
];

export function isSystemFolderName(name: string): boolean {
  const lower = name.trim().toLowerCase();
  return (
    SYSTEM_FOLDER_PRIORITY.includes(lower) ||
    lower === 'download' ||
    lower.startsWith('whatsapp') ||
    lower === 'movies' ||
    lower === 'music' ||
    lower === 'recordings' ||
    lower === 'screen recordings' ||
    lower === 'telegram' ||
    lower === 'snapchat' ||
    lower === 'bluetooth'
  );
}

export function normalizeSystemFolderName(name: string): string {
  const lower = name.trim().toLowerCase();
  if (lower === 'download' || lower === 'downloads') return 'Downloads';
  if (lower === 'camera') return 'Camera';
  if (lower === 'screenshots') return 'Screenshots';
  if (lower.startsWith('whatsapp')) return 'WhatsApp';
  if (lower === 'pictures') return 'Pictures';
  if (lower === 'instagram') return 'Instagram';
  if (lower === 'dcim') return 'DCIM';
  return name.trim();
}

export function getSystemFolderRank(name: string): number {
  const lower = name.trim().toLowerCase();
  if (lower === 'camera') return 0;
  if (lower === 'screenshots') return 1;
  if (lower === 'downloads' || lower === 'download') return 2;
  if (lower.startsWith('whatsapp')) return 3;
  if (lower === 'pictures') return 4;
  if (lower === 'instagram') return 5;
  if (lower === 'dcim') return 6;
  return 50;
}

/**
 * Natural numerical comparator supporting leading integers, decimals (1.1, 1.3, 2.0, 2.1),
 * and multi-segment numbers (e.g., 1_arun < 1.3_sanjay < 2.0_ganesh < 2.1_asassh).
 */
export function compareNatural(a: string, b: string): number {
  const tokenize = (s: string) =>
    s
      .trim()
      .toLowerCase()
      .split(/(\d+(?:\.\d+)?)/g)
      .filter(Boolean);

  const ta = tokenize(a);
  const tb = tokenize(b);
  const len = Math.max(ta.length, tb.length);

  for (let i = 0; i < len; i++) {
    const partA = ta[i];
    const partB = tb[i];
    if (partA === undefined) return -1;
    if (partB === undefined) return 1;

    const isNumA = /^\d+(?:\.\d+)?$/.test(partA);
    const isNumB = /^\d+(?:\.\d+)?$/.test(partB);

    if (isNumA && isNumB) {
      const segA = partA.split('.').map(Number);
      const segB = partB.split('.').map(Number);
      const segLen = Math.max(segA.length, segB.length);
      for (let j = 0; j < segLen; j++) {
        const va = segA[j] ?? -1;
        const vb = segB[j] ?? -1;
        if (va !== vb) return va - vb;
      }
      continue;
    }

    if (isNumA !== isNumB) {
      return isNumA ? -1 : 1;
    }

    const cmp = partA.localeCompare(partB);
    if (cmp !== 0) return cmp;
  }
  return 0;
}

export function sortMediaItems(items: MediaItem[], sortBy: SortOption): MediaItem[] {
  const copy = [...items];
  switch (sortBy) {
    case 'dateModifiedAsc':
      return copy.sort((a, b) => a.dateModified - b.dateModified);
    case 'dateAddedDesc':
      return copy.sort((a, b) => b.dateAdded - a.dateAdded);
    case 'dateAddedAsc':
      return copy.sort((a, b) => a.dateAdded - b.dateAdded);
    case 'nameAsc':
      return copy.sort((a, b) => compareNatural(a.name, b.name));
    case 'nameDesc':
      return copy.sort((a, b) => compareNatural(b.name, a.name));
    case 'sizeDesc':
      return copy.sort((a, b) => b.sizeBytes - a.sizeBytes);
    case 'sizeAsc':
      return copy.sort((a, b) => a.sizeBytes - b.sizeBytes);
    case 'durationDesc':
      return copy.sort((a, b) => b.durationMs - a.durationMs);
    case 'dateModifiedDesc':
    default:
      return copy.sort((a, b) => b.dateModified - a.dateModified);
  }
}

export function getItemThumbSrc(item?: MediaItem): string | undefined {
  if (!item) return undefined;
  return item.thumbnailDataUrl || item.thumbFileUri || (item.mediaType === 'image' ? item.objectUrl : undefined);
}

export function buildOrganizedFolders(
  items: MediaItem[],
  parentGroupOrder: string[],
  hiddenFolders: string[],
  includeHidden = false
): {
  systemFolders: FolderSummary[];
  localGroups: { groupName: string; folders: FolderSummary[] }[];
  allOrderedFolders: FolderSummary[];
} {
  const folderMap = new Map<string, FolderSummary>();

  for (const item of items) {
    if (item.isTrashed || item.isVaulted) continue;

    const normalizedFolderName = item.isSystemFolder
      ? normalizeSystemFolderName(item.folderName)
      : item.folderName;
    const key = item.isSystemFolder
      ? `sys:${normalizedFolderName.toLowerCase()}`
      : item.folderId;

    const existing = folderMap.get(key);
    if (existing) {
      existing.items.push(item);
      if (item.dateModified > existing.latestModified) {
        existing.latestModified = item.dateModified;
      }
    } else {
      folderMap.set(key, {
        id: key,
        name: normalizedFolderName,
        parentGroup: item.isSystemFolder ? 'Primary' : item.parentGroup,
        isSystemFolder: item.isSystemFolder,
        isHidden: hiddenFolders.includes(key) || hiddenFolders.includes(item.folderId),
        items: [item],
        coverItem: item,
        previewThumbs: [],
        latestModified: item.dateModified,
      });
    }
  }

  const allFolders = Array.from(folderMap.values()).filter(
    (f) => includeHidden || !f.isHidden
  );

  for (const f of allFolders) {
    f.items.sort((a, b) => b.dateModified - a.dateModified);
    f.coverItem = f.items.find((it) => Boolean(getItemThumbSrc(it))) || f.items[0];
    const thumbs: string[] = [];
    for (const it of f.items) {
      const src = getItemThumbSrc(it);
      if (src) {
        thumbs.push(src);
        if (thumbs.length >= 4) break;
      }
    }
    f.previewThumbs = thumbs;
  }

  const systemFolders = allFolders
    .filter((f) => f.isSystemFolder)
    .sort((a, b) => {
      const ra = getSystemFolderRank(a.name);
      const rb = getSystemFolderRank(b.name);
      if (ra !== rb) return ra - rb;
      return compareNatural(a.name, b.name);
    });

  const localFolders = allFolders.filter((f) => !f.isSystemFolder);
  const groupMap = new Map<string, FolderSummary[]>();
  for (const lf of localFolders) {
    const groupKey = lf.parentGroup || 'Local Folders';
    const arr = groupMap.get(groupKey) || [];
    arr.push(lf);
    groupMap.set(groupKey, arr);
  }

  for (const [, list] of groupMap) {
    list.sort((a, b) => compareNatural(a.name, b.name));
  }

  const groupNames = Array.from(groupMap.keys()).sort((a, b) => {
    const idxA = parentGroupOrder.indexOf(a);
    const idxB = parentGroupOrder.indexOf(b);
    if (idxA !== -1 && idxB !== -1) return idxA - idxB;
    if (idxA !== -1) return -1;
    if (idxB !== -1) return 1;
    return compareNatural(a, b);
  });

  const localGroups = groupNames.map((groupName) => ({
    groupName,
    folders: groupMap.get(groupName) || [],
  }));

  const allOrderedFolders = [
    ...systemFolders,
    ...localGroups.flatMap((g) => g.folders),
  ];

  return { systemFolders, localGroups, allOrderedFolders };
}

export function formatDuration(ms: number): string {
  if (!ms || ms <= 0) return '0:00';
  const totalSec = Math.floor(ms / 1000);
  const hours = Math.floor(totalSec / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  if (hours > 0) {
    return `${hours}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  return `${mins}:${String(secs).padStart(2, '0')}`;
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(1)} MB`;
  return `${(mb / 1024).toFixed(2)} GB`;
}

export function getRemainingTrashDays(expiresAtMs: number | null): number {
  if (!expiresAtMs) return 30;
  const diff = expiresAtMs - Date.now();
  return Math.max(0, Math.ceil(diff / (24 * 60 * 60 * 1000)));
}
