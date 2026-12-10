import { AppSettings, MediaItem, Playlist, VideoBookmark } from '../types/media';

const DB_NAME = 'doom_media_db';
const DB_VERSION = 1;
const STORE_MEDIA = 'media_cache';
const STORE_BLOBS = 'media_blobs';
const STORE_PLAYLISTS = 'playlists';
const STORE_BOOKMARKS = 'bookmarks';
const STORE_SETTINGS = 'settings';

const SETTINGS_KEY = 'app_settings';
export const TRASH_RETENTION_MS = 30 * 24 * 60 * 60 * 1000;

export const DEFAULT_SETTINGS: AppSettings = {
  theme: 'dark',
  startupTab: 'albums',
  startupSection: 'all',
  homeLayout: 'grid',
  gridColumns: 4,
  tilePreviewStyle: 'collage2x2',
  showTopZone: true,
  defaultSort: 'dateModifiedDesc',
  showFilenames: false,
  compactGrid: false,
  showContinueWatching: true,
  showHiddenFolders: false,
  reducedMotion: false,
  playerNavMode: 'vertical',
  longPressMode: 'speed2x',
  autoPlayNext: true,
  continueVideoAudioLocked: true,
  lockScreenMediaMode: 'both',
  orientationPreference: 'auto',
  pauseOnHeadphoneDisconnect: true,
  playbackSpeed: 1,
  audioPlaybackSpeed: 1,
  repeatMode: 'off',
  shuffleEnabled: false,
  aspectRatio: 'fit',
  resumeBehavior: 'resume',
  brightnessGestureEnabled: true,
  volumeGestureEnabled: true,
  hiddenFolders: [],
  appLockEnabled: false,
  appLockPinHash: null,
  appLockPinSalt: null,
  pinHash: null,
  pinSalt: null,
  pinFailedAttempts: 0,
  pinLockedUntilMs: 0,
  parentGroupOrder: [],
  horizontalFolderOrder: [],
  recentSearches: [],
  equalizer: {
    enabled: false,
    preset: 'Flat',
    bands: [0, 0, 0, 0, 0],
  },
};

let dbPromise: Promise<IDBDatabase> | null = null;

function openDB(): Promise<IDBDatabase> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_MEDIA)) {
        db.createObjectStore(STORE_MEDIA, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_BLOBS)) {
        db.createObjectStore(STORE_BLOBS, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_PLAYLISTS)) {
        db.createObjectStore(STORE_PLAYLISTS, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_BOOKMARKS)) {
        db.createObjectStore(STORE_BOOKMARKS, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_SETTINGS)) {
        db.createObjectStore(STORE_SETTINGS, { keyPath: 'key' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => {
      dbPromise = null;
      reject(req.error);
    };
  });
  return dbPromise;
}

async function withStore<T>(
  storeName: string,
  mode: IDBTransactionMode,
  fn: (store: IDBObjectStore) => IDBRequest<T>
): Promise<T> {
  const db = await openDB();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(storeName, mode);
    const store = tx.objectStore(storeName);
    const req = fn(store);
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function loadAllMediaFromDb(): Promise<MediaItem[]> {
  try {
    const items = await withStore<MediaItem[]>(STORE_MEDIA, 'readonly', (s) => s.getAll());
    return items || [];
  } catch {
    return [];
  }
}

export async function saveMediaItemsBulk(items: MediaItem[]): Promise<void> {
  if (items.length === 0) return;
  const db = await openDB();
  // Chunk bulk writes to keep main thread fluid for 10,000+ records
  const CHUNK = 500;
  for (let i = 0; i < items.length; i += CHUNK) {
    const slice = items.slice(i, i + CHUNK);
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_MEDIA, 'readwrite');
      const store = tx.objectStore(STORE_MEDIA);
      for (const item of slice) {
        const { objectUrl: _ignored, ...serializable } = item;
        // Strip massive base64 thumbnails from native items so IDB stays fast & compact
        if (serializable.sourceKind === 'native' && serializable.thumbnailDataUrl?.startsWith('data:')) {
          serializable.thumbnailDataUrl = undefined;
        }
        store.put(serializable);
      }
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  }
}

export async function saveMediaItem(item: MediaItem): Promise<void> {
  const { objectUrl: _ignored, ...serializable } = item;
  if (serializable.sourceKind === 'native' && serializable.thumbnailDataUrl?.startsWith('data:')) {
    serializable.thumbnailDataUrl = undefined;
  }
  await withStore(STORE_MEDIA, 'readwrite', (s) => s.put(serializable));
}

export async function deleteMediaItemsPermanently(ids: string[]): Promise<void> {
  if (ids.length === 0) return;
  const db = await openDB();
  return new Promise((resolve, reject) => {
    const tx = db.transaction([STORE_MEDIA, STORE_BLOBS], 'readwrite');
    const mediaStore = tx.objectStore(STORE_MEDIA);
    const blobStore = tx.objectStore(STORE_BLOBS);
    for (const id of ids) {
      mediaStore.delete(id);
      blobStore.delete(id);
    }
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

export async function saveMediaBlob(id: string, blob: Blob): Promise<void> {
  await withStore(STORE_BLOBS, 'readwrite', (s) => s.put({ id, blob }));
}

export async function getMediaBlob(id: string): Promise<Blob | null> {
  try {
    const record = await withStore<{ id: string; blob: Blob } | undefined>(
      STORE_BLOBS,
      'readonly',
      (s) => s.get(id)
    );
    return record?.blob ?? null;
  } catch {
    return null;
  }
}

export async function purgeExpiredTrash(items: MediaItem[]): Promise<MediaItem[]> {
  const now = Date.now();
  const expiredIds: string[] = [];
  const remaining: MediaItem[] = [];
  for (const item of items) {
    if (item.isTrashed && item.expiresAtMs && item.expiresAtMs <= now) {
      expiredIds.push(item.id);
    } else {
      remaining.push(item);
    }
  }
  if (expiredIds.length > 0) {
    await deleteMediaItemsPermanently(expiredIds);
  }
  return remaining;
}

export async function loadSettingsFromDb(): Promise<AppSettings> {
  try {
    const saved = await withStore<{ key: string; value: Partial<AppSettings> } | undefined>(
      STORE_SETTINGS,
      'readonly',
      (s) => s.get(SETTINGS_KEY)
    );
    if (!saved?.value) return DEFAULT_SETTINGS;
    // Migrate legacy 'horizontal' layout value to 'list'
    const rawLayout = saved.value.homeLayout as string | undefined;
    const homeLayout: AppSettings['homeLayout'] =
      rawLayout === 'horizontal' || rawLayout === 'list'
        ? 'list'
        : rawLayout === 'filemanager'
        ? 'filemanager'
        : 'grid';
    const needsLockScreenMigration =
      typeof localStorage !== 'undefined' &&
      !localStorage.getItem('doom_lockscreen_video_default_v1');

    const merged: AppSettings = {
      ...DEFAULT_SETTINGS,
      ...saved.value,
      homeLayout,
      ...(needsLockScreenMigration ? { continueVideoAudioLocked: true } : {}),
      equalizer: {
        ...DEFAULT_SETTINGS.equalizer,
        ...(saved.value.equalizer || {}),
      },
    };

    if (needsLockScreenMigration) {
      try {
        localStorage.setItem('doom_lockscreen_video_default_v1', '1');
        saveSettingsToDb(merged).catch(() => {});
      } catch {
        // ignore storage restrictions
      }
    }
    return merged;
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export async function saveSettingsToDb(settings: AppSettings): Promise<void> {
  await withStore(STORE_SETTINGS, 'readwrite', (s) =>
    s.put({ key: SETTINGS_KEY, value: settings })
  );
}

export async function loadPlaylistsFromDb(): Promise<Playlist[]> {
  try {
    return (await withStore<Playlist[]>(STORE_PLAYLISTS, 'readonly', (s) => s.getAll())) || [];
  } catch {
    return [];
  }
}

export async function savePlaylistToDb(playlist: Playlist): Promise<void> {
  await withStore(STORE_PLAYLISTS, 'readwrite', (s) => s.put(playlist));
}

export async function deletePlaylistFromDb(id: string): Promise<void> {
  await withStore(STORE_PLAYLISTS, 'readwrite', (s) => s.delete(id));
}

export async function loadBookmarksFromDb(): Promise<VideoBookmark[]> {
  try {
    return (await withStore<VideoBookmark[]>(STORE_BOOKMARKS, 'readonly', (s) => s.getAll())) || [];
  } catch {
    return [];
  }
}

export async function saveBookmarkToDb(bookmark: VideoBookmark): Promise<void> {
  await withStore(STORE_BOOKMARKS, 'readwrite', (s) => s.put(bookmark));
}

export async function deleteBookmarkFromDb(id: string): Promise<void> {
  await withStore(STORE_BOOKMARKS, 'readwrite', (s) => s.delete(id));
}

export async function clearThumbnailCache(): Promise<void> {
  const items = await loadAllMediaFromDb();
  const updated = items.map((m) => ({ ...m, thumbnailDataUrl: undefined }));
  await saveMediaItemsBulk(updated);
}

export async function hashPinWithSalt(pin: string, salt: string, namespace = 'EDITH_VAULT'): Promise<string> {
  const data = new TextEncoder().encode(`${salt}:${pin}:${namespace}`);
  const digest = await crypto.subtle.digest('SHA-256', data);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export async function verifySaltedPinHash(pin: string, salt: string, storedHash: string): Promise<boolean> {
  const edithHash = await hashPinWithSalt(pin, salt, 'EDITH_VAULT');
  if (edithHash === storedHash) return true;
  const doomHash = await hashPinWithSalt(pin, salt, 'DOOM_VAULT');
  return doomHash === storedHash;
}
