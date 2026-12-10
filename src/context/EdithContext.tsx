import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import {
  AppSettings,
  EqualizerState,
  HomeTab,
  LibrarySection,
  MediaItem,
  Playlist,
  StorageVolumeInfo,
  TopZoneFilter,
  VideoBookmark,
} from '../types/media';
import {
  clearThumbnailCache,
  DEFAULT_SETTINGS,
  deleteBookmarkFromDb,
  deleteMediaItemsPermanently,
  deletePlaylistFromDb,
  getMediaBlob,
  hashPinWithSalt,
  loadAllMediaFromDb,
  loadBookmarksFromDb,
  loadPlaylistsFromDb,
  loadSettingsFromDb,
  purgeExpiredTrash,
  saveBookmarkToDb,
  saveMediaItem,
  saveMediaItemsBulk,
  savePlaylistToDb,
  saveSettingsToDb,
  TRASH_RETENTION_MS,
  verifySaltedPinHash,
} from '../db/indexedDb';
import {
  createPlayableTestLibrary,
  ingestDeviceFiles,
  pickDirectoryViaFileSystemApi,
} from '../utils/mediaScanner';
import { buildOrganizedFolders } from '../utils/sorting';
import {
  buildNativeMediaStreamUrl,
  checkNativeMediaPermissions,
  copyNativeFiles,
  fetchNativeThumbnailsBatch,
  getNativeStorageVolumes,
  isNativeAndroid,
  moveNativeFiles,
  nativeCreateNomedia,
  nativeDeletePermanentItems,
  nativeEnterPip,
  nativeOpenColorOsBatterySettings,
  nativePausePlayback,
  nativeRenameMedia,
  nativeRestoreItems,
  nativeSetPlaybackRepeatMode,
  nativeSetPlaybackShuffle,
  nativeSetPlaybackSpeed,
  nativeSetSystemVolume,
  nativeSetWallpaper,
  nativeSetWindowBrightness,
  nativeShareMedia,
  nativeStopPlayback,
  nativeSyncPlaybackQueue,
  nativeTrashItems,
  nativeUpdatePlaybackState,
  NativePermissionStatus,
  pickNativeSafFolder,
  registerAndroidHardwareBackHandler,
  registerAppLifecyclePauseHandler,
  registerNativeMediaChangeListener,
  registerNativePlaybackSyncListener,
  requestNativeAllFilesAccess,
  requestNativeMediaPermissions,
  scanNativeMediaStore,
  setNativeScreenOrientation,
} from '../native/edithBridge';
import { clearThumbOverrides, getThumbOverride, setThumbOverridesBatch } from '../utils/thumbStore';

export const EQ_PRESETS: Record<string, [number, number, number, number, number]> = {
  Flat: [0, 0, 0, 0, 0],
  'Bass Boost': [7, 5, 1, 0, 2],
  Vocal: [-2, 1, 5, 4, 1],
  Rock: [5, 2, -1, 3, 5],
  Electronic: [6, 3, 0, 4, 6],
};

interface ToastMessage {
  id: string;
  text: string;
}

interface EdithContextValue {
  items: MediaItem[];
  playlists: Playlist[];
  bookmarks: VideoBookmark[];
  settings: AppSettings;
  isLoading: boolean;
  isImporting: boolean;
  nativeAndroid: boolean;
  nativePermission: NativePermissionStatus | null;
  storageVolumes: StorageVolumeInfo[];
  allFilesAccess: boolean;
  refreshStorageVolumes: () => Promise<void>;
  requestAllFilesPermission: () => Promise<void>;

  // Navigation & Overlays
  activeTab: HomeTab;
  setActiveTab: (tab: HomeTab) => void;
  topZoneSection: TopZoneFilter;
  setTopZoneSection: (section: TopZoneFilter) => void;
  searchOpen: boolean;
  setSearchOpen: (open: boolean) => void;
  librarySection: LibrarySection;
  setLibrarySection: (section: LibrarySection) => void;
  openFolderId: string | null;
  setOpenFolderId: (id: string | null) => void;
  openTrashView: boolean;
  setOpenTrashView: (open: boolean) => void;
  settingsOpen: boolean;
  setSettingsOpen: (open: boolean) => void;
  equalizerOpen: boolean;
  setEqualizerOpen: (open: boolean) => void;
  duplicatesOpen: boolean;
  setDuplicatesOpen: (open: boolean) => void;
  storageOpen: boolean;
  setStorageOpen: (open: boolean) => void;
  playerInfoOpen: boolean;
  setPlayerInfoOpen: (open: boolean) => void;
  playerQuickPanelOpen: boolean;
  setPlayerQuickPanelOpen: (open: boolean) => void;
  handleBackAction: () => boolean;

  // App Lock
  appLocked: boolean;
  setAppLockPin: (pin: string) => Promise<void>;
  verifyAppLockPin: (pin: string) => Promise<boolean>;
  disableAppLock: () => Promise<void>;
  lockAppNow: () => void;

  // Media URL resolver & lazy async thumbnails
  resolveMediaUrl: (item: MediaItem) => Promise<string>;
  getCachedUrl: (id: string) => string | undefined;
  requestThumbForItem: (item: MediaItem) => void;

  // Selection & Move / Copy Paste
  selectedIds: string[];
  isSelecting: boolean;
  toggleSelectId: (id: string) => void;
  setSelectedIdsList: (ids: string[]) => void;
  clearSelection: () => void;
  moveClipboardIds: string[];
  clipboardMode: 'move' | 'copy' | null;
  startMoveSelection: (ids: string[]) => void;
  startCopySelection: (ids: string[]) => void;
  cancelMoveSelection: () => void;
  executeMoveHere: (
    targetFolderId: string,
    targetFolderName: string,
    targetParentGroup: string,
    targetIsSystem: boolean,
    targetDirPath?: string
  ) => Promise<void>;

  // Native & Library Actions
  requestNativePermissions: () => Promise<void>;
  scanDeviceLibrary: () => Promise<void>;
  importDirectory: () => Promise<void>;
  importFiles: (fileList: FileList | File[]) => Promise<void>;
  seedTestLibrary: () => Promise<void>;
  toggleFavorite: (ids: string[]) => Promise<void>;
  moveToTrash: (ids: string[]) => Promise<void>;
  restoreFromTrash: (ids: string[]) => Promise<void>;
  deletePermanently: (ids: string[]) => Promise<void>;
  moveToVault: (ids: string[]) => Promise<void>;
  restoreFromVault: (ids: string[]) => Promise<void>;
  renameItem: (id: string, newName: string) => Promise<void>;
  savePosition: (id: string, positionMs: number) => Promise<void>;
  clearWatchHistory: () => Promise<void>;
  shareMediaItems: (itemsToShare: MediaItem[], title?: string) => Promise<void>;
  setAsWallpaper: (item: MediaItem) => Promise<void>;
  openBatterySettingsGuide: () => Promise<void>;
  toggleFolderHidden: (folderId: string) => Promise<void>;
  moveParentGroup: (groupName: string, direction: 'up' | 'down') => Promise<void>;
  reorderHorizontalFolders: (newOrder: string[]) => Promise<void>;
  addRecentSearch: (query: string) => Promise<void>;
  clearRecentSearches: () => Promise<void>;

  // Playlists & Bookmarks
  createPlaylist: (name: string, initialIds?: string[]) => Promise<void>;
  renamePlaylist: (id: string, name: string) => Promise<void>;
  deletePlaylist: (id: string) => Promise<void>;
  addItemsToPlaylist: (playlistId: string, itemIds: string[]) => Promise<void>;
  removeItemFromPlaylist: (playlistId: string, itemId: string) => Promise<void>;
  reorderPlaylistItems: (playlistId: string, fromIdx: number, toIdx: number) => Promise<void>;
  addBookmark: (mediaId: string, positionMs: number, label: string) => Promise<void>;
  removeBookmark: (bookmarkId: string) => Promise<void>;

  // Settings & Private Safe 6-PIN
  updateSettings: (partial: Partial<AppSettings>) => Promise<void>;
  updateEqualizer: (eq: EqualizerState) => Promise<void>;
  setVaultPin: (pin: string) => Promise<void>;
  verifyVaultPin: (pin: string) => Promise<{ ok: boolean; waitSeconds?: number }>;
  vaultUnlocked: boolean;
  lockVault: () => void;
  clearCache: () => Promise<void>;

  // Unified Single-Source-of-Truth Playback Engine
  playbackQueue: MediaItem[];
  queueIndex: number;
  activeMedia: MediaItem | null;
  viewerOpen: boolean;
  isPlaying: boolean;
  playbackTimeMs: number;
  playbackDurationMs: number;
  volume: number;
  brightness: number;
  sleepTimerEndsAt: number | null;
  backgroundSeekRequest: { id: string; positionMs: number; nonce: number } | null;
  audioElementRef: React.RefObject<HTMLAudioElement | null>;
  openMediaInPlayer: (item: MediaItem, queue: MediaItem[]) => void;
  closePlayerToMini: () => void;
  reopenFromMiniPlayer: () => void;
  stopAndClearPlayback: () => void;
  togglePlayPause: () => void;
  setPlayingState: (playing: boolean) => void;
  nextTrack: (fromAutoEnd?: boolean) => void;
  prevTrack: () => void;
  jumpToQueueIndex: (idx: number) => void;
  seekAudioToMs: (ms: number) => void;
  setVolume: (v: number) => void;
  setBrightness: (b: number) => void;
  setPlaybackProgress: (timeMs: number, durationMs: number) => void;
  setSleepTimerMinutes: (mins: number | null) => void;
  triggerPipMode: () => Promise<void>;

  organizedFolders: ReturnType<typeof buildOrganizedFolders>;
  toasts: ToastMessage[];
  showToast: (text: string) => void;
}

const EdithContext = createContext<EdithContextValue | null>(null);

export const EdithProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [items, setItems] = useState<MediaItem[]>([]);
  const [playlists, setPlaylists] = useState<Playlist[]>([]);
  const [bookmarks, setBookmarks] = useState<VideoBookmark[]>([]);
  const [settings, setSettings] = useState<AppSettings>(DEFAULT_SETTINGS);
  const [isLoading, setIsLoading] = useState(true);
  const [isImporting, setIsImporting] = useState(false);

  const nativeAndroid = isNativeAndroid();
  const [nativePermission, setNativePermission] = useState<NativePermissionStatus | null>(null);
  const [storageVolumes, setStorageVolumes] = useState<StorageVolumeInfo[]>([]);
  const [allFilesAccess, setAllFilesAccess] = useState(false);

  const [activeTab, setActiveTab] = useState<HomeTab>('albums');
  const [topZoneSection, setTopZoneSection] = useState<TopZoneFilter>('all');
  const [searchOpen, setSearchOpen] = useState(false);
  const [librarySection, setLibrarySection] = useState<LibrarySection>('overview');
  const [openFolderId, setOpenFolderId] = useState<string | null>(null);
  const [openTrashView, setOpenTrashView] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [equalizerOpen, setEqualizerOpen] = useState(false);
  const [duplicatesOpen, setDuplicatesOpen] = useState(false);
  const [storageOpen, setStorageOpen] = useState(false);
  const [playerInfoOpen, setPlayerInfoOpen] = useState(false);
  const [playerQuickPanelOpen, setPlayerQuickPanelOpen] = useState(false);
  const [appLocked, setAppLocked] = useState(false);

  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [moveClipboardIds, setMoveClipboardIds] = useState<string[]>([]);
  const [clipboardMode, setClipboardMode] = useState<'move' | 'copy' | null>(null);
  const [vaultUnlocked, setVaultUnlocked] = useState(false);
  const [toasts, setToasts] = useState<ToastMessage[]>([]);

  // Unified Playback State
  const [playbackQueueIds, setPlaybackQueueIds] = useState<string[]>([]);
  const [queueIndex, setQueueIndex] = useState(0);
  const [viewerOpen, setViewerOpen] = useState(false);
  const [isPlaying, setIsPlaying] = useState(false);
  const [playbackTimeMs, setPlaybackTimeMs] = useState(0);
  const [playbackDurationMs, setPlaybackDurationMs] = useState(0);
  const [volume, setVolumeState] = useState(0.85);
  const [brightness, setBrightnessState] = useState(1);
  const [sleepTimerEndsAt, setSleepTimerEndsAt] = useState<number | null>(null);
  const [backgroundSeekRequest, setBackgroundSeekRequest] = useState<{
    id: string;
    positionMs: number;
    nonce: number;
  } | null>(null);

  const urlCacheRef = useRef<Map<string, string>>(new Map());
  const audioElementRef = useRef<HTMLAudioElement | null>(null);
  const audioCtxRef = useRef<AudioContext | null>(null);
  const eqFiltersRef = useRef<BiquadFilterNode[]>([]);
  const mediaSourceConnectedRef = useRef(false);

  // Priority LIFO thumbnail queue + continuous drain (never stalls, zero setItems churn)
  const pendingThumbQueueRef = useRef<Array<{ id: string; uri: string; mediaType: string }>>([]);
  const queuedThumbIdsRef = useRef<Set<string>>(new Set());
  const thumbKickTimerRef = useRef<number | null>(null);
  const lastScanAtRef = useRef<number>(0);
  const mediaDirtyRef = useRef<boolean>(false);
  const playbackTimeRef = useRef<number>(0);
  const lastTelemetrySentAtRef = useRef<number>(0);

  const showToast = useCallback((text: string) => {
    const id = `${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
    setToasts((prev) => [...prev.slice(-2), { id, text }]);
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 2400);
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.classList.remove('dark', 'darkblue', 'reduced-motion');
    if (settings.theme === 'dark') root.classList.add('dark');
    else if (settings.theme === 'darkblue') root.classList.add('darkblue');
    if (settings.reducedMotion) root.classList.add('reduced-motion');
  }, [settings.theme, settings.reducedMotion]);

  useEffect(() => {
    if (nativeAndroid) {
      setNativeScreenOrientation(settings.orientationPreference).catch(() => {});
    }
  }, [nativeAndroid, settings.orientationPreference]);

  const refreshStorageVolumes = useCallback(async () => {
    if (!nativeAndroid) {
      // Browser estimate fallback
      let used = 0;
      let quota = 128 * 1024 * 1024 * 1024;
      try {
        const est = await navigator.storage?.estimate?.();
        if (est?.quota && est.quota > 0) quota = est.quota;
        if (est?.usage && est.usage > 0) used = est.usage;
      } catch {
        // ignore
      }
      setStorageVolumes([
        {
          id: 'internal',
          name: 'Internal Storage',
          kind: 'internal',
          path: '/storage/emulated/0',
          totalBytes: quota,
          usedBytes: used,
          freeBytes: Math.max(0, quota - used),
        },
      ]);
      setAllFilesAccess(true);
      return;
    }
    const res = await getNativeStorageVolumes();
    if (res.available && res.volumes.length > 0) {
      setStorageVolumes(res.volumes);
      setAllFilesAccess(res.allFilesAccess);
    }
  }, [nativeAndroid]);

  const requestAllFilesPermission = useCallback(async () => {
    await requestNativeAllFilesAccess();
    window.setTimeout(() => {
      refreshStorageVolumes();
    }, 1000);
  }, [refreshStorageVolumes]);

  const mergeNativeItemsIntoLibrary = useCallback(async (nativeItems: MediaItem[]) => {
    if (nativeItems.length === 0) return;
    lastScanAtRef.current = Date.now();
    mediaDirtyRef.current = false;

    const preCached = nativeItems
      .filter((ni) => Boolean(ni.thumbFileUri))
      .map((ni) => ({ id: ni.id, thumbSrc: ni.thumbFileUri as string }));
    if (preCached.length > 0) {
      setThumbOverridesBatch(preCached);
    }

    setItems((prev) => {
      const existingByUri = new Map<string, MediaItem>();
      for (const m of prev) {
        if (m.contentUri) existingByUri.set(m.contentUri, m);
      }
      const nonNative = prev.filter((m) => m.sourceKind !== 'native');
      const changedOrNew: MediaItem[] = [];
      const mergedNative = nativeItems.map((ni) => {
        const old = ni.contentUri ? existingByUri.get(ni.contentUri) : undefined;
        if (!old) {
          changedOrNew.push(ni);
          return ni;
        }
        const merged: MediaItem = {
          ...ni,
          id: old.id,
          lastPositionMs: old.lastPositionMs,
          lastPlayedAt: old.lastPlayedAt,
          isFavorite: old.isFavorite,
          isVaulted: old.isVaulted,
          thumbFileUri: ni.thumbFileUri || old.thumbFileUri,
        };
        if (
          old.name !== merged.name ||
          old.dateModified !== merged.dateModified ||
          old.folderId !== merged.folderId ||
          old.sizeBytes !== merged.sizeBytes ||
          old.filePath !== merged.filePath
        ) {
          changedOrNew.push(merged);
        }
        return merged;
      });
      if (changedOrNew.length > 0) {
        saveMediaItemsBulk(changedOrNew).catch(() => {});
      }
      return [...mergedNative, ...nonNative];
    });
  }, []);

  const drainingWorkersRef = useRef<number>(0);

  const drainThumbQueue = useCallback(async () => {
    if (drainingWorkersRef.current >= 3) return;
    drainingWorkersRef.current += 1;
    try {
      while (pendingThumbQueueRef.current.length > 0) {
        // FIFO visible-first batching (IntersectionObserver queues visible viewport tiles first)
        const batch = pendingThumbQueueRef.current.splice(0, 12);
        if (batch.length === 0) break;
        const res = await fetchNativeThumbnailsBatch(batch);
        if (res.length > 0) {
          setThumbOverridesBatch(res);
        }
      }
    } finally {
      drainingWorkersRef.current = Math.max(0, drainingWorkersRef.current - 1);
      if (pendingThumbQueueRef.current.length > 0) {
        window.setTimeout(() => {
          drainThumbQueue().catch(() => {});
        }, 12);
      }
    }
  }, []);

  const requestThumbForItem = useCallback(
    (item: MediaItem) => {
      if (!isNativeAndroid()) return;
      if (
        getThumbOverride(item.id) ||
        item.thumbFileUri ||
        item.thumbnailDataUrl ||
        !item.contentUri
      ) {
        return;
      }
      if (item.mediaType !== 'image' && item.mediaType !== 'video' && item.mediaType !== 'audio') return;

      if (queuedThumbIdsRef.current.has(item.id)) return;
      queuedThumbIdsRef.current.add(item.id);
      pendingThumbQueueRef.current.push({
        id: item.id,
        uri: item.contentUri,
        mediaType: item.mediaType,
      });

      if (thumbKickTimerRef.current) return;
      thumbKickTimerRef.current = window.setTimeout(() => {
        thumbKickTimerRef.current = null;
        drainThumbQueue().catch(() => {});
        if (pendingThumbQueueRef.current.length > 10) {
          drainThumbQueue().catch(() => {});
        }
        if (pendingThumbQueueRef.current.length > 22) {
          drainThumbQueue().catch(() => {});
        }
      }, 16);
    },
    [drainThumbQueue]
  );

  // Cache-first immediate boot (<120ms) + non-blocking native scan + real-time MediaStore observer
  useEffect(() => {
    let active = true;
    (async () => {
      const [loadedSettings, loadedMedia, loadedPlaylists, loadedBookmarks] = await Promise.all([
        loadSettingsFromDb(),
        loadAllMediaFromDb(),
        loadPlaylistsFromDb(),
        loadBookmarksFromDb(),
      ]);
      const cleanedMedia = await purgeExpiredTrash(loadedMedia);
      if (!active) return;

      setSettings(loadedSettings);
      setTopZoneSection(loadedSettings.startupSection || 'all');
      if (loadedSettings.appLockEnabled && loadedSettings.appLockPinHash) {
        setAppLocked(true);
      }
      setItems(cleanedMedia);
      setPlaylists(loadedPlaylists);
      setBookmarks(loadedBookmarks);
      setIsLoading(false);

      refreshStorageVolumes().catch(() => {});

      if (isNativeAndroid()) {
        const perm = await checkNativeMediaPermissions();
        if (!active) return;
        setNativePermission(perm);
        if (perm.granted || perm.partial) {
          const scan = await scanNativeMediaStore();
          if (active && scan.items.length > 0) {
            await mergeNativeItemsIntoLibrary(scan.items);
          }
        }
      }
    })();

    const unregMediaObserver = registerNativeMediaChangeListener(async () => {
      if (!isNativeAndroid()) return;
      mediaDirtyRef.current = true;
      const scan = await scanNativeMediaStore();
      if (active && scan.items.length > 0) {
        await mergeNativeItemsIntoLibrary(scan.items);
      }
      refreshStorageVolumes().catch(() => {});
    });

    return () => {
      active = false;
      unregMediaObserver();
    };
  }, [mergeNativeItemsIntoLibrary, refreshStorageVolumes]);

  // Sync lock-screen / Media3 notification events back into JS
  useEffect(() => {
    if (!nativeAndroid) return;
    return registerNativePlaybackSyncListener((sync) => {
      setIsPlaying(sync.isPlaying);
      if (sync.positionMs >= 0) {
        playbackTimeRef.current = sync.positionMs;
        setPlaybackTimeMs(sync.positionMs);
      }
      let resolvedId = sync.activeId;
      if (sync.activeId) {
        const idx = playbackQueueIds.indexOf(sync.activeId);
        if (idx !== -1 && idx !== queueIndex) {
          setQueueIndex(idx);
        }
      } else {
        resolvedId = playbackQueueIds[queueIndex] || '';
      }
      if (sync.returnedFromBackground && resolvedId) {
        setBackgroundSeekRequest({
          id: resolvedId,
          positionMs: Math.max(0, sync.positionMs),
          nonce: Date.now(),
        });
      }
    });
  }, [nativeAndroid, playbackQueueIds, queueIndex]);

  useEffect(() => {
    const interval = window.setInterval(async () => {
      const cleaned = await purgeExpiredTrash(items);
      if (cleaned.length !== items.length) {
        setItems(cleaned);
      }
    }, 60 * 60 * 1000);
    return () => window.clearInterval(interval);
  }, [items]);

  const resolveMediaUrl = useCallback(async (item: MediaItem): Promise<string> => {
    const existing = urlCacheRef.current.get(item.id);
    if (existing && (!isNativeAndroid() || !existing.startsWith('content://'))) {
      return existing;
    }
    if (isNativeAndroid()) {
      const nativeRef = item.contentUri || item.filePath;
      if (nativeRef) {
        const streamUrl = buildNativeMediaStreamUrl(nativeRef, item.mimeType);
        if (streamUrl) {
          urlCacheRef.current.set(item.id, streamUrl);
          return streamUrl;
        }
      }
    }
    if (item.objectUrl && (!isNativeAndroid() || item.objectUrl.includes('/_doom_content_'))) {
      urlCacheRef.current.set(item.id, item.objectUrl);
      return item.objectUrl;
    }
    if (item.contentUri && !isNativeAndroid()) {
      urlCacheRef.current.set(item.id, item.contentUri);
      return item.contentUri;
    }
    const blob = await getMediaBlob(item.blobId || item.id);
    if (!blob) return item.thumbnailDataUrl || item.thumbFileUri || '';
    const url = URL.createObjectURL(blob);
    urlCacheRef.current.set(item.id, url);
    return url;
  }, []);

  const getCachedUrl = useCallback((id: string) => {
    const cached = urlCacheRef.current.get(id);
    if (cached && isNativeAndroid() && cached.startsWith('content://')) {
      return undefined;
    }
    return cached;
  }, []);

  const organizedFolders = useMemo(() => {
    return buildOrganizedFolders(
      items,
      settings.parentGroupOrder,
      settings.hiddenFolders,
      settings.showHiddenFolders
    );
  }, [items, settings.parentGroupOrder, settings.hiddenFolders, settings.showHiddenFolders]);

  const playbackQueue = useMemo(() => {
    const map = new Map(items.map((i) => [i.id, i]));
    return playbackQueueIds.map((id) => map.get(id)).filter((x): x is MediaItem => Boolean(x));
  }, [items, playbackQueueIds]);

  const activeMedia = playbackQueue[queueIndex] || null;

  const ensureAudioGraph = useCallback(() => {
    const audioEl = audioElementRef.current;
    if (!audioEl || mediaSourceConnectedRef.current) return;
    try {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const source = ctx.createMediaElementSource(audioEl);
      const freqs = [60, 230, 910, 3600, 14000];
      const filters = freqs.map((freq, idx) => {
        const filter = ctx.createBiquadFilter();
        filter.type = idx === 0 ? 'lowshelf' : idx === freqs.length - 1 ? 'highshelf' : 'peaking';
        filter.frequency.value = freq;
        filter.Q.value = 1.0;
        filter.gain.value = settings.equalizer.enabled ? settings.equalizer.bands[idx] : 0;
        return filter;
      });
      source.connect(filters[0]);
      for (let i = 0; i < filters.length - 1; i++) {
        filters[i].connect(filters[i + 1]);
      }
      filters[filters.length - 1].connect(ctx.destination);
      audioCtxRef.current = ctx;
      eqFiltersRef.current = filters;
      mediaSourceConnectedRef.current = true;
    } catch {
      // ignore WebAudio failures
    }
  }, [settings.equalizer]);

  useEffect(() => {
    eqFiltersRef.current.forEach((f, idx) => {
      f.gain.value = settings.equalizer.enabled ? settings.equalizer.bands[idx] : 0;
    });
  }, [settings.equalizer]);

  useEffect(() => {
    const audioEl = audioElementRef.current;
    if (!audioEl) return;
    audioEl.volume = volume;
    audioEl.playbackRate = settings.audioPlaybackSpeed;
  }, [volume, settings.audioPlaybackSpeed]);

  const setVolume = useCallback((v: number) => {
    const clamped = Math.max(0, Math.min(1, v));
    setVolumeState(clamped);
    if (isNativeAndroid()) {
      nativeSetSystemVolume(clamped).catch(() => {});
    }
  }, []);

  const setBrightness = useCallback((b: number) => {
    const clamped = Math.max(0.2, Math.min(1.4, b));
    setBrightnessState(clamped);
    if (isNativeAndroid()) {
      nativeSetWindowBrightness(Math.min(1, clamped)).catch(() => {});
    }
  }, []);

  useEffect(() => {
    const audioEl = audioElementRef.current;
    if (!audioEl) return;

    if (!activeMedia || activeMedia.mediaType !== 'audio') {
      if (!audioEl.paused) audioEl.pause();
      audioEl.removeAttribute('src');
      return;
    }

    let cancelled = false;
    (async () => {
      const url = await resolveMediaUrl(activeMedia);
      if (cancelled || !audioElementRef.current) return;
      if (audioElementRef.current.src !== url) {
        audioElementRef.current.src = url;
        if (
          settings.resumeBehavior !== 'restart' &&
          activeMedia.lastPositionMs > 500 &&
          activeMedia.durationMs > 1500 &&
          activeMedia.lastPositionMs < activeMedia.durationMs - 1000
        ) {
          audioElementRef.current.currentTime = activeMedia.lastPositionMs / 1000;
        }
      }
      if (isPlaying) {
        ensureAudioGraph();
        if (audioCtxRef.current?.state === 'suspended') {
          audioCtxRef.current.resume().catch(() => {});
        }
        audioElementRef.current.play().catch(() => {});
      } else {
        audioElementRef.current.pause();
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [
    activeMedia?.id,
    activeMedia?.mediaType,
    isPlaying,
    resolveMediaUrl,
    ensureAudioGraph,
    settings.resumeBehavior,
  ]);

  useEffect(() => {
    if (!backgroundSeekRequest || !activeMedia || activeMedia.mediaType !== 'audio') return;
    if (backgroundSeekRequest.id !== activeMedia.id) return;
    const audioEl = audioElementRef.current;
    if (!audioEl) return;
    audioEl.currentTime = Math.max(0, backgroundSeekRequest.positionMs / 1000);
    if (isPlaying) {
      ensureAudioGraph();
      audioEl.play().catch(() => {});
    }
  }, [backgroundSeekRequest, activeMedia, isPlaying, ensureAudioGraph]);

  useEffect(() => {
    const targets = [
      playbackQueue[queueIndex - 1],
      playbackQueue[queueIndex + 1],
      playbackQueue[queueIndex + 2],
    ].filter(Boolean);
    targets.forEach((item) => {
      if (item) resolveMediaUrl(item).catch(() => {});
    });
  }, [playbackQueue, queueIndex, resolveMediaUrl]);

  const updateSettings = useCallback(async (partial: Partial<AppSettings>) => {
    setSettings((prev) => {
      const next = { ...prev, ...partial };
      saveSettingsToDb(next).catch(() => {});
      return next;
    });
  }, []);

  const updateEqualizer = useCallback(
    async (eq: EqualizerState) => {
      await updateSettings({ equalizer: eq });
    },
    [updateSettings]
  );

  const savePosition = useCallback(async (id: string, positionMs: number) => {
    const now = Date.now();
    setItems((prev) => {
      const idx = prev.findIndex((m) => m.id === id);
      if (idx === -1) return prev;
      const updated = { ...prev[idx], lastPositionMs: positionMs, lastPlayedAt: now };
      saveMediaItem(updated).catch(() => {});
      const copy = [...prev];
      copy[idx] = updated;
      return copy;
    });
  }, []);

  const clearWatchHistory = useCallback(async () => {
    const updatedList: MediaItem[] = [];
    setItems((prev) =>
      prev.map((m) => {
        if (m.lastPlayedAt === 0 && m.lastPositionMs === 0) return m;
        const next = { ...m, lastPlayedAt: 0, lastPositionMs: 0 };
        updatedList.push(next);
        return next;
      })
    );
    if (updatedList.length > 0) {
      await saveMediaItemsBulk(updatedList);
    }
    showToast('Continue watching history cleared');
  }, [showToast]);

  const openMediaInPlayer = useCallback(
    (item: MediaItem, queue: MediaItem[]) => {
      const ids = queue.map((q) => q.id);
      const idx = Math.max(0, ids.indexOf(item.id));
      const startPos = settings.resumeBehavior === 'restart' ? 0 : item.lastPositionMs || 0;
      setPlaybackQueueIds(ids);
      setQueueIndex(idx);
      setPlaybackTimeMs(startPos);
      setPlaybackDurationMs(item.durationMs || 0);
      setPlayerInfoOpen(false);
      setPlayerQuickPanelOpen(false);
      const isMediaPlayable = item.mediaType === 'video' || item.mediaType === 'audio';
      setIsPlaying(isMediaPlayable);
      setViewerOpen(true);
      savePosition(item.id, startPos);

      if (isNativeAndroid() && isMediaPlayable) {
        const playableOnly = queue.filter((q) => q.mediaType === 'video' || q.mediaType === 'audio');
        const playableIdx = Math.max(0, playableOnly.findIndex((q) => q.id === item.id));
        const winStart = Math.max(0, playableIdx - 25);
        const winEnd = Math.min(playableOnly.length, playableIdx + 55);
        const windowedQueue = playableOnly.slice(winStart, winEnd);
        const windowedIdx = Math.max(0, playableIdx - winStart);
        nativeSyncPlaybackQueue(
          windowedQueue,
          windowedIdx,
          startPos,
          settings.continueVideoAudioLocked,
          settings.lockScreenMediaMode
        ).catch(() => {});
        nativeUpdatePlaybackState({
          activeId: item.id,
          mediaType: item.mediaType,
          isPlaying: true,
          positionMs: startPos,
          speed: item.mediaType === 'audio' ? settings.audioPlaybackSpeed : settings.playbackSpeed,
          continueVideoAudioLocked: settings.continueVideoAudioLocked,
          lockScreenMode: settings.lockScreenMediaMode,
        }).catch(() => {});
      }
    },
    [
      savePosition,
      settings.resumeBehavior,
      settings.continueVideoAudioLocked,
      settings.lockScreenMediaMode,
      settings.audioPlaybackSpeed,
      settings.playbackSpeed,
    ]
  );

  const closePlayerToMini = useCallback(() => {
    setPlayerInfoOpen(false);
    setPlayerQuickPanelOpen(false);
    setViewerOpen(false);
    if (
      activeMedia?.mediaType === 'image' ||
      activeMedia?.mediaType === 'document' ||
      activeMedia?.mediaType === 'code' ||
      activeMedia?.mediaType === 'apk' ||
      activeMedia?.mediaType === 'archive'
    ) {
      setPlaybackQueueIds([]);
      setIsPlaying(false);
      if (isNativeAndroid()) nativeStopPlayback().catch(() => {});
    }
  }, [activeMedia?.mediaType]);

  const reopenFromMiniPlayer = useCallback(() => {
    if (!activeMedia) return;
    setViewerOpen(true);
  }, [activeMedia]);

  const stopAndClearPlayback = useCallback(() => {
    setIsPlaying(false);
    setViewerOpen(false);
    setPlayerInfoOpen(false);
    setPlayerQuickPanelOpen(false);
    setPlaybackQueueIds([]);
    setQueueIndex(0);
    if (audioElementRef.current) {
      audioElementRef.current.pause();
      audioElementRef.current.removeAttribute('src');
    }
    if (isNativeAndroid()) {
      nativeStopPlayback().catch(() => {});
    }
  }, []);

  // Lock-screen / background track filtering helper
  const isAllowedWhenLocked = useCallback(
    (m: MediaItem) => {
      if (settings.lockScreenMediaMode === 'audio') return m.mediaType === 'audio';
      if (settings.lockScreenMediaMode === 'video') return m.mediaType === 'video';
      return m.mediaType === 'audio' || m.mediaType === 'video';
    },
    [settings.lockScreenMediaMode]
  );

  const nextTrack = useCallback(
    (fromAutoEnd = false) => {
      if (playbackQueue.length === 0) return;

      if (fromAutoEnd && settings.repeatMode === 'one') {
        const target = playbackQueue[queueIndex];
        setPlaybackTimeMs(0);
        if (target?.mediaType === 'audio' && audioElementRef.current) {
          audioElementRef.current.currentTime = 0;
          audioElementRef.current.play().catch(() => {});
        }
        setIsPlaying(true);
        return;
      }

      const lockedOrBackground = document.hidden;
      let nextIdx = queueIndex + 1;

      if (settings.shuffleEnabled && playbackQueue.length > 1) {
        const candidates = lockedOrBackground
          ? playbackQueue.map((m, i) => (isAllowedWhenLocked(m) ? i : -1)).filter((i) => i !== -1)
          : playbackQueue.map((_, i) => i);
        if (candidates.length > 1) {
          do {
            nextIdx = candidates[Math.floor(Math.random() * candidates.length)];
          } while (nextIdx === queueIndex);
        }
      } else {
        if (nextIdx >= playbackQueue.length) {
          if (fromAutoEnd && settings.repeatMode === 'off' && !settings.autoPlayNext) {
            setIsPlaying(false);
            return;
          }
          nextIdx = 0;
        }
        if (lockedOrBackground) {
          let guard = 0;
          while (guard < playbackQueue.length && !isAllowedWhenLocked(playbackQueue[nextIdx])) {
            nextIdx = (nextIdx + 1) % playbackQueue.length;
            guard++;
          }
        }
      }

      const target = playbackQueue[nextIdx];
      const startPos = settings.resumeBehavior === 'restart' ? 0 : target?.lastPositionMs || 0;
      playbackTimeRef.current = startPos;
      setQueueIndex(nextIdx);
      setPlaybackTimeMs(startPos);
      setPlaybackDurationMs(target?.durationMs || 0);
      if (target) {
        const playable = target.mediaType === 'video' || target.mediaType === 'audio';
        setIsPlaying(playable);
        savePosition(target.id, startPos);
        if (target.mediaType !== 'audio' && audioElementRef.current) {
          audioElementRef.current.pause();
        }
        if (isNativeAndroid()) {
          if (playable) {
            nativeUpdatePlaybackState({
              activeId: target.id,
              mediaType: target.mediaType,
              isPlaying: true,
              positionMs: startPos,
              speed:
                target.mediaType === 'audio'
                  ? settings.audioPlaybackSpeed
                  : settings.playbackSpeed,
              continueVideoAudioLocked: settings.continueVideoAudioLocked,
              lockScreenMode: settings.lockScreenMediaMode,
            }).catch(() => {});
          } else {
            nativePausePlayback().catch(() => {});
          }
        }
      }
    },
    [
      playbackQueue,
      queueIndex,
      settings.repeatMode,
      settings.shuffleEnabled,
      settings.autoPlayNext,
      settings.resumeBehavior,
      settings.audioPlaybackSpeed,
      settings.playbackSpeed,
      settings.continueVideoAudioLocked,
      settings.lockScreenMediaMode,
      isAllowedWhenLocked,
      savePosition,
    ]
  );

  const prevTrack = useCallback(() => {
    if (playbackQueue.length === 0) return;
    const lockedOrBackground = document.hidden;
    let prevIdx = (queueIndex - 1 + playbackQueue.length) % playbackQueue.length;
    if (lockedOrBackground) {
      let guard = 0;
      while (guard < playbackQueue.length && !isAllowedWhenLocked(playbackQueue[prevIdx])) {
        prevIdx = (prevIdx - 1 + playbackQueue.length) % playbackQueue.length;
        guard++;
      }
    }
    const target = playbackQueue[prevIdx];
    const startPos = settings.resumeBehavior === 'restart' ? 0 : target?.lastPositionMs || 0;
    playbackTimeRef.current = startPos;
    setQueueIndex(prevIdx);
    setPlaybackTimeMs(startPos);
    setPlaybackDurationMs(target?.durationMs || 0);
    if (target) {
      const playable = target.mediaType === 'video' || target.mediaType === 'audio';
      setIsPlaying(playable);
      savePosition(target.id, startPos);
      if (target.mediaType !== 'audio' && audioElementRef.current) {
        audioElementRef.current.pause();
      }
      if (isNativeAndroid()) {
        if (playable) {
          nativeUpdatePlaybackState({
            activeId: target.id,
            mediaType: target.mediaType,
            isPlaying: true,
            positionMs: startPos,
            speed:
              target.mediaType === 'audio'
                ? settings.audioPlaybackSpeed
                : settings.playbackSpeed,
            continueVideoAudioLocked: settings.continueVideoAudioLocked,
            lockScreenMode: settings.lockScreenMediaMode,
          }).catch(() => {});
        } else {
          nativePausePlayback().catch(() => {});
        }
      }
    }
  }, [
    playbackQueue,
    queueIndex,
    settings.resumeBehavior,
    settings.audioPlaybackSpeed,
    settings.playbackSpeed,
    settings.continueVideoAudioLocked,
    settings.lockScreenMediaMode,
    isAllowedWhenLocked,
    savePosition,
  ]);

  const jumpToQueueIndex = useCallback(
    (idx: number) => {
      if (idx < 0 || idx >= playbackQueue.length) return;
      const target = playbackQueue[idx];
      const startPos = settings.resumeBehavior === 'restart' ? 0 : target.lastPositionMs || 0;
      playbackTimeRef.current = startPos;
      setQueueIndex(idx);
      setPlaybackTimeMs(startPos);
      setPlaybackDurationMs(target.durationMs || 0);
      const playable = target.mediaType === 'video' || target.mediaType === 'audio';
      setIsPlaying(playable);
      savePosition(target.id, startPos);
      if (target.mediaType !== 'audio' && audioElementRef.current) {
        audioElementRef.current.pause();
      }
      if (isNativeAndroid()) {
        if (playable) {
          nativeUpdatePlaybackState({
            activeId: target.id,
            mediaType: target.mediaType,
            isPlaying: true,
            positionMs: startPos,
            speed:
              target.mediaType === 'audio'
                ? settings.audioPlaybackSpeed
                : settings.playbackSpeed,
            continueVideoAudioLocked: settings.continueVideoAudioLocked,
            lockScreenMode: settings.lockScreenMediaMode,
          }).catch(() => {});
        } else {
          nativePausePlayback().catch(() => {});
        }
      }
    },
    [
      playbackQueue,
      settings.resumeBehavior,
      settings.audioPlaybackSpeed,
      settings.playbackSpeed,
      settings.continueVideoAudioLocked,
      settings.lockScreenMediaMode,
      savePosition,
    ]
  );

  const togglePlayPause = useCallback(() => {
    if (!activeMedia || (activeMedia.mediaType !== 'video' && activeMedia.mediaType !== 'audio')) return;
    setIsPlaying((p) => !p);
  }, [activeMedia]);

  const seekAudioToMs = useCallback(
    (ms: number) => {
      if (audioElementRef.current && activeMedia?.mediaType === 'audio') {
        audioElementRef.current.currentTime = Math.max(0, ms / 1000);
        setPlaybackTimeMs(ms);
      }
    },
    [activeMedia?.mediaType]
  );

  const setPlaybackProgress = useCallback(
    (timeMs: number, durationMs: number) => {
      playbackTimeRef.current = timeMs;
      setPlaybackTimeMs(timeMs);
      if (durationMs > 0) setPlaybackDurationMs(durationMs);

      if (isNativeAndroid() && activeMedia) {
        const now = Date.now();
        if (now - lastTelemetrySentAtRef.current >= 900) {
          lastTelemetrySentAtRef.current = now;
          nativeUpdatePlaybackState({
            activeId: activeMedia.id,
            mediaType: activeMedia.mediaType,
            isPlaying,
            positionMs: timeMs,
            speed:
              activeMedia.mediaType === 'audio'
                ? settings.audioPlaybackSpeed
                : settings.playbackSpeed,
            continueVideoAudioLocked: settings.continueVideoAudioLocked,
            lockScreenMode: settings.lockScreenMediaMode,
          }).catch(() => {});
        }
      }
    },
    [
      activeMedia,
      isPlaying,
      settings.audioPlaybackSpeed,
      settings.playbackSpeed,
      settings.continueVideoAudioLocked,
      settings.lockScreenMediaMode,
    ]
  );

  // Keep native Media3 plugin in sync with live track/play/speed/repeat/shuffle changes
  useEffect(() => {
    if (!isNativeAndroid() || !activeMedia) return;
    nativeUpdatePlaybackState({
      activeId: activeMedia.id,
      mediaType: activeMedia.mediaType,
      isPlaying,
      positionMs: playbackTimeRef.current,
      speed:
        activeMedia.mediaType === 'audio'
          ? settings.audioPlaybackSpeed
          : settings.playbackSpeed,
      continueVideoAudioLocked: settings.continueVideoAudioLocked,
      lockScreenMode: settings.lockScreenMediaMode,
    }).catch(() => {});
  }, [
    activeMedia?.id,
    activeMedia?.mediaType,
    isPlaying,
    settings.audioPlaybackSpeed,
    settings.playbackSpeed,
    settings.continueVideoAudioLocked,
    settings.lockScreenMediaMode,
  ]);

  useEffect(() => {
    if (!isNativeAndroid()) return;
    nativeSetPlaybackRepeatMode(settings.repeatMode).catch(() => {});
  }, [settings.repeatMode]);

  useEffect(() => {
    if (!isNativeAndroid()) return;
    nativeSetPlaybackShuffle(settings.shuffleEnabled).catch(() => {});
  }, [settings.shuffleEnabled]);

  useEffect(() => {
    if (!isNativeAndroid() || !activeMedia) return;
    const spd =
      activeMedia.mediaType === 'audio'
        ? settings.audioPlaybackSpeed
        : settings.playbackSpeed;
    nativeSetPlaybackSpeed(spd).catch(() => {});
  }, [activeMedia?.mediaType, settings.audioPlaybackSpeed, settings.playbackSpeed]);

  useEffect(() => {
    if (!sleepTimerEndsAt) return;
    const id = window.setInterval(() => {
      if (Date.now() >= sleepTimerEndsAt) {
        setIsPlaying(false);
        setSleepTimerEndsAt(null);
        showToast('Sleep timer paused playback');
      }
    }, 1000);
    return () => window.clearInterval(id);
  }, [sleepTimerEndsAt, showToast]);

  const setSleepTimerMinutes = useCallback(
    (mins: number | null) => {
      if (!mins) {
        setSleepTimerEndsAt(null);
        showToast('Sleep timer cleared');
      } else {
        setSleepTimerEndsAt(Date.now() + mins * 60 * 1000);
        showToast(`Sleep timer set for ${mins}m`);
      }
    },
    [showToast]
  );

  // MediaSession lock-screen metadata & artwork sync
  useEffect(() => {
    if (!('mediaSession' in navigator) || !activeMedia) return;
    if (activeMedia.mediaType !== 'audio' && activeMedia.mediaType !== 'video') return;

    try {
      const thumb = activeMedia.thumbnailDataUrl || activeMedia.thumbFileUri;
      const artwork = thumb ? [{ src: thumb, sizes: '240x240', type: 'image/jpeg' }] : [];
      navigator.mediaSession.metadata = new MediaMetadata({
        title: activeMedia.name.replace(/\.[^.]+$/, ''),
        artist: activeMedia.artist || activeMedia.folderName,
        album: activeMedia.folderName,
        artwork,
      });
      navigator.mediaSession.playbackState = isPlaying ? 'playing' : 'paused';
    } catch {
      // ignore on older WebViews
    }

    const safeSetHandler = (action: MediaSessionAction, handler: MediaSessionActionHandler | null) => {
      try {
        navigator.mediaSession.setActionHandler(action, handler);
      } catch {
        // unsupported
      }
    };

    safeSetHandler('play', () => setIsPlaying(true));
    safeSetHandler('pause', () => setIsPlaying(false));
    safeSetHandler('nexttrack', () => nextTrack(true));
    safeSetHandler('previoustrack', () => prevTrack());
    safeSetHandler('seekto', (details) => {
      if (details.seekTime !== undefined && activeMedia.mediaType === 'audio') {
        seekAudioToMs(details.seekTime * 1000);
      }
    });

    return () => {
      safeSetHandler('play', null);
      safeSetHandler('pause', null);
      safeSetHandler('nexttrack', null);
      safeSetHandler('previoustrack', null);
      safeSetHandler('seekto', null);
    };
  }, [activeMedia, isPlaying, nextTrack, prevTrack, seekAudioToMs]);

  useEffect(() => {
    if (!settings.pauseOnHeadphoneDisconnect || !navigator.mediaDevices?.addEventListener) return;
    const onDeviceChange = () => {
      if (isPlaying) {
        setIsPlaying(false);
        showToast('Audio output changed — playback paused');
      }
    };
    navigator.mediaDevices.addEventListener('devicechange', onDeviceChange);
    return () => navigator.mediaDevices.removeEventListener('devicechange', onDeviceChange);
  }, [settings.pauseOnHeadphoneDisconnect, isPlaying, showToast]);

  useEffect(() => {
    const handleBackground = () => {
      setVaultUnlocked(false);
      const allowBackground =
        Boolean(activeMedia) &&
        isPlaying &&
        ((activeMedia?.mediaType === 'video' &&
          settings.continueVideoAudioLocked &&
          settings.lockScreenMediaMode !== 'audio') ||
          (activeMedia?.mediaType === 'audio' && settings.lockScreenMediaMode !== 'video'));

      // Grab exact live video timestamp before WebView pauses DOM media elements
      const liveVideoEl = document.querySelector('video') as HTMLVideoElement | null;
      const liveAudioEl = audioElementRef.current;
      let liveMs = playbackTimeRef.current;
      if (activeMedia?.mediaType === 'video' && liveVideoEl) {
        liveMs = Math.round((liveVideoEl.currentTime || 0) * 1000);
        if (!liveVideoEl.paused) liveVideoEl.pause();
      } else if (activeMedia?.mediaType === 'audio' && liveAudioEl) {
        liveMs = Math.round((liveAudioEl.currentTime || 0) * 1000);
        if (!liveAudioEl.paused) liveAudioEl.pause();
      }

      if (isNativeAndroid() && activeMedia) {
        nativeUpdatePlaybackState({
          activeId: activeMedia.id,
          mediaType: activeMedia.mediaType,
          isPlaying: allowBackground,
          positionMs: liveMs,
          continueVideoAudioLocked: settings.continueVideoAudioLocked,
          lockScreenMode: settings.lockScreenMediaMode,
        }).catch(() => {});
        if (!allowBackground) {
          nativePausePlayback().catch(() => {});
        }
      }

      if (!allowBackground && isPlaying) {
        setIsPlaying(false);
      }
    };

    const handleResume = async () => {
      if (isNativeAndroid()) {
        refreshStorageVolumes().catch(() => {});
        const now = Date.now();
        if (mediaDirtyRef.current || now - lastScanAtRef.current > 45000) {
          const scan = await scanNativeMediaStore().catch(() => null);
          if (scan && scan.items.length > 0) {
            await mergeNativeItemsIntoLibrary(scan.items);
          }
        }
      }
    };

    const onVisibility = () => {
      if (document.hidden) handleBackground();
    };

    document.addEventListener('visibilitychange', onVisibility);
    const unregNative = registerAppLifecyclePauseHandler(handleBackground, handleResume);
    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      unregNative();
    };
  }, [
    activeMedia,
    isPlaying,
    settings.continueVideoAudioLocked,
    settings.lockScreenMediaMode,
    mergeNativeItemsIntoLibrary,
    refreshStorageVolumes,
  ]);

  const handleBackAction = useCallback((): boolean => {
    if (settingsOpen) {
      setSettingsOpen(false);
      return true;
    }
    if (equalizerOpen) {
      setEqualizerOpen(false);
      return true;
    }
    if (duplicatesOpen) {
      setDuplicatesOpen(false);
      return true;
    }
    if (storageOpen) {
      setStorageOpen(false);
      return true;
    }
    if (playerInfoOpen) {
      setPlayerInfoOpen(false);
      return true;
    }
    if (playerQuickPanelOpen) {
      setPlayerQuickPanelOpen(false);
      return true;
    }
    if (viewerOpen) {
      closePlayerToMini();
      return true;
    }
    if (selectedIds.length > 0) {
      setSelectedIds([]);
      return true;
    }
    if (moveClipboardIds.length > 0) {
      setMoveClipboardIds([]);
      setClipboardMode(null);
      return true;
    }
    if (searchOpen) {
      setSearchOpen(false);
      return true;
    }
    if (openTrashView) {
      setOpenTrashView(false);
      return true;
    }
    if (openFolderId) {
      setOpenFolderId(null);
      return true;
    }
    if (topZoneSection !== 'all') {
      setTopZoneSection('all');
      return true;
    }
    return false;
  }, [
    settingsOpen,
    equalizerOpen,
    duplicatesOpen,
    storageOpen,
    playerInfoOpen,
    playerQuickPanelOpen,
    viewerOpen,
    closePlayerToMini,
    selectedIds.length,
    moveClipboardIds.length,
    searchOpen,
    openTrashView,
    openFolderId,
    topZoneSection,
  ]);

  useEffect(() => {
    const unregHardwareBack = registerAndroidHardwareBackHandler(handleBackAction);
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') handleBackAction();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      unregHardwareBack();
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [handleBackAction]);

  const requestNativePermissions = useCallback(async () => {
    const status = await requestNativeMediaPermissions();
    setNativePermission(status);
    if (status.granted || status.partial) {
      setIsImporting(true);
      try {
        const scan = await scanNativeMediaStore();
        await mergeNativeItemsIntoLibrary(scan.items);
        refreshStorageVolumes().catch(() => {});
        showToast(`Indexed ${scan.items.length} files`);
      } finally {
        setIsImporting(false);
      }
    } else {
      showToast('Storage permission needed to load phone files');
    }
  }, [mergeNativeItemsIntoLibrary, refreshStorageVolumes, showToast]);

  const scanDeviceLibrary = useCallback(async () => {
    setIsImporting(true);
    try {
      const scan = await scanNativeMediaStore();
      if (scan.available) {
        if (scan.permissionStatus) setNativePermission(scan.permissionStatus);
        await mergeNativeItemsIntoLibrary(scan.items);
        await refreshStorageVolumes();
        showToast(`Refreshed ${scan.items.length} files`);
      } else {
        showToast('Use Open Device Folder to load files in Web Preview');
      }
    } finally {
      setIsImporting(false);
    }
  }, [mergeNativeItemsIntoLibrary, refreshStorageVolumes, showToast]);

  const importDirectory = useCallback(async () => {
    setIsImporting(true);
    try {
      if (isNativeAndroid()) {
        const saf = await pickNativeSafFolder();
        if (saf.available && saf.items.length > 0) {
          await saveMediaItemsBulk(saf.items);
          setItems((prev) => [...saf.items, ...prev]);
          showToast(`Loaded ${saf.items.length} files from folder`);
          return;
        }
      }
      const collected = await pickDirectoryViaFileSystemApi();
      const ingested = await ingestDeviceFiles(collected);
      if (ingested.length > 0) {
        await saveMediaItemsBulk(ingested);
        setItems((prev) => [...ingested, ...prev]);
        showToast(`Imported ${ingested.length} files`);
      } else {
        showToast('No supported files found in folder');
      }
    } catch (err) {
      if ((err as Error)?.message === 'UNSUPPORTED') {
        showToast('Use Add Files picker on this browser');
      }
    } finally {
      setIsImporting(false);
    }
  }, [showToast]);

  const importFiles = useCallback(
    async (fileList: FileList | File[]) => {
      const arr = Array.from(fileList);
      if (arr.length === 0) return;
      setIsImporting(true);
      try {
        const mapped = arr.map((file) => ({
          file,
          relativePath: file.webkitRelativePath || file.name,
        }));
        const ingested = await ingestDeviceFiles(mapped);
        if (ingested.length > 0) {
          await saveMediaItemsBulk(ingested);
          setItems((prev) => [...ingested, ...prev]);
          showToast(`Added ${ingested.length} files`);
        } else {
          showToast('No supported files selected');
        }
      } finally {
        setIsImporting(false);
      }
    },
    [showToast]
  );

  const seedTestLibrary = useCallback(async () => {
    setIsImporting(true);
    try {
      const seeded = await createPlayableTestLibrary();
      await saveMediaItemsBulk(seeded);
      setItems((prev) => [...seeded, ...prev]);
      showToast(`Created ${seeded.length} sample files`);
    } finally {
      setIsImporting(false);
    }
  }, [showToast]);

  const toggleFavorite = useCallback(async (ids: string[]) => {
    const idSet = new Set(ids);
    const updatedList: MediaItem[] = [];
    setItems((prev) =>
      prev.map((m) => {
        if (!idSet.has(m.id)) return m;
        const next = { ...m, isFavorite: !m.isFavorite };
        updatedList.push(next);
        return next;
      })
    );
    await saveMediaItemsBulk(updatedList);
  }, []);

  const moveToTrash = useCallback(
    async (ids: string[]) => {
      const targets = items.filter((m) => ids.includes(m.id));
      if (isNativeAndroid()) {
        await nativeTrashItems(targets).catch(() => {});
      }
      const idSet = new Set(ids);
      const now = Date.now();
      const updatedList: MediaItem[] = [];
      setItems((prev) =>
        prev.map((m) => {
          if (!idSet.has(m.id)) return m;
          const next: MediaItem = {
            ...m,
            isTrashed: true,
            trashedAtMs: now,
            expiresAtMs: now + TRASH_RETENTION_MS,
            isVaulted: false,
          };
          updatedList.push(next);
          return next;
        })
      );
      await saveMediaItemsBulk(updatedList);
      setSelectedIds([]);
      showToast(`Moved ${ids.length} item${ids.length > 1 ? 's' : ''} to Recently Deleted (30d)`);
    },
    [items, showToast]
  );

  const restoreFromTrash = useCallback(
    async (ids: string[]) => {
      const targets = items.filter((m) => ids.includes(m.id));
      if (isNativeAndroid()) {
        await nativeRestoreItems(targets).catch(() => {});
      }
      const idSet = new Set(ids);
      const updatedList: MediaItem[] = [];
      setItems((prev) =>
        prev.map((m) => {
          if (!idSet.has(m.id)) return m;
          const next: MediaItem = {
            ...m,
            isTrashed: false,
            trashedAtMs: null,
            expiresAtMs: null,
          };
          updatedList.push(next);
          return next;
        })
      );
      await saveMediaItemsBulk(updatedList);
      setSelectedIds([]);
      showToast(`Restored ${ids.length} item${ids.length > 1 ? 's' : ''}`);
    },
    [items, showToast]
  );

  const deletePermanently = useCallback(
    async (ids: string[]) => {
      const targets = items.filter((m) => ids.includes(m.id));
      if (isNativeAndroid()) {
        await nativeDeletePermanentItems(targets).catch(() => {});
      }
      const idSet = new Set(ids);
      ids.forEach((id) => {
        const url = urlCacheRef.current.get(id);
        if (url && url.startsWith('blob:')) {
          URL.revokeObjectURL(url);
        }
        urlCacheRef.current.delete(id);
      });
      setItems((prev) => prev.filter((m) => !idSet.has(m.id)));
      await deleteMediaItemsPermanently(ids);
      setSelectedIds([]);
      showToast(`Permanently deleted ${ids.length} item${ids.length > 1 ? 's' : ''}`);
    },
    [items, showToast]
  );

  const moveToVault = useCallback(
    async (ids: string[]) => {
      const idSet = new Set(ids);
      const updatedList: MediaItem[] = [];
      setItems((prev) =>
        prev.map((m) => {
          if (!idSet.has(m.id)) return m;
          const next = { ...m, isVaulted: true, isTrashed: false };
          updatedList.push(next);
          return next;
        })
      );
      await saveMediaItemsBulk(updatedList);
      setSelectedIds([]);
      showToast(`Moved ${ids.length} item${ids.length > 1 ? 's' : ''} to Private Safe`);
    },
    [showToast]
  );

  const restoreFromVault = useCallback(
    async (ids: string[]) => {
      const idSet = new Set(ids);
      const updatedList: MediaItem[] = [];
      setItems((prev) =>
        prev.map((m) => {
          if (!idSet.has(m.id)) return m;
          const next = { ...m, isVaulted: false };
          updatedList.push(next);
          return next;
        })
      );
      await saveMediaItemsBulk(updatedList);
      setSelectedIds([]);
      showToast(`Restored ${ids.length} item${ids.length > 1 ? 's' : ''} from Private Safe`);
    },
    [showToast]
  );

  const renameItem = useCallback(
    async (id: string, newName: string) => {
      const trimmed = newName.trim();
      if (!trimmed) return;
      const target = items.find((m) => m.id === id);
      let nativeRes: { nativeHandled: boolean; ok: boolean; newUri?: string } = {
        nativeHandled: false,
        ok: false,
      };
      if (target && isNativeAndroid()) {
        nativeRes = await nativeRenameMedia(target, trimmed).catch(() => ({
          nativeHandled: false,
          ok: false,
        }));
      }

      let updated: MediaItem | null = null;
      setItems((prev) =>
        prev.map((m) => {
          if (m.id !== id) return m;
          updated = {
            ...m,
            name: trimmed,
            contentUri: nativeRes.newUri || m.contentUri,
            dateModified: Date.now(),
          };
          return updated;
        })
      );
      if (updated) {
        await saveMediaItem(updated);
        showToast(nativeRes.nativeHandled ? 'Renamed on device' : 'Renamed');
      }
    },
    [items, showToast]
  );

  const shareMediaItems = useCallback(
    async (itemsToShare: MediaItem[], title?: string) => {
      if (itemsToShare.length === 0) return;

      if (isNativeAndroid()) {
        const res = await nativeShareMedia(itemsToShare, title).catch(() => ({
          nativeHandled: false,
          ok: false,
        }));
        if (res.nativeHandled && res.ok) return;
      }

      const files: File[] = [];
      for (const item of itemsToShare) {
        const blob = await getMediaBlob(item.blobId || item.id);
        if (blob) {
          files.push(new File([blob], item.name, { type: item.mimeType || blob.type }));
        }
      }

      const nav = navigator as Navigator & { canShare?: (data: ShareData) => boolean };
      if (files.length > 0 && nav.share && nav.canShare?.({ files })) {
        try {
          await nav.share({ title: title || itemsToShare[0].name, files });
          return;
        } catch {
          // cancelled
        }
      }

      if (files.length === 1) {
        const url = URL.createObjectURL(files[0]);
        const a = document.createElement('a');
        a.href = url;
        a.download = files[0].name;
        a.click();
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
        showToast('Saved file copy for sharing');
        return;
      }

      if (navigator.share) {
        try {
          await navigator.share({
            title: title || itemsToShare[0].name,
            text: itemsToShare.map((i) => i.name).join('\n'),
          });
          return;
        } catch {
          return;
        }
      }

      await navigator.clipboard?.writeText(itemsToShare.map((i) => i.name).join('\n'));
      showToast('Copied file names to clipboard');
    },
    [showToast]
  );

  const setAsWallpaper = useCallback(
    async (item: MediaItem) => {
      if (isNativeAndroid()) {
        const res = await nativeSetWallpaper(item).catch(() => ({
          nativeHandled: false,
          ok: false,
        }));
        if (res.nativeHandled && res.ok) {
          showToast('Wallpaper updated');
          return;
        }
      }
      const url = await resolveMediaUrl(item);
      if (url) {
        const a = document.createElement('a');
        a.href = url;
        a.download = item.name;
        a.click();
      }
      showToast('Saved image copy');
    },
    [resolveMediaUrl, showToast]
  );

  const openBatterySettingsGuide = useCallback(async () => {
    if (isNativeAndroid()) {
      const opened = await nativeOpenColorOsBatterySettings().catch(() => false);
      if (opened) return;
    }
    showToast('Battery Settings → Allow background activity for lock-screen playback');
  }, [showToast]);

  const toggleSelectId = useCallback((id: string) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
  }, []);

  const setSelectedIdsList = useCallback((ids: string[]) => {
    setSelectedIds(Array.from(new Set(ids)));
  }, []);

  const clearSelection = useCallback(() => {
    setSelectedIds([]);
  }, []);

  const startMoveSelection = useCallback(
    (ids: string[]) => {
      setMoveClipboardIds(ids);
      setClipboardMode('move');
      setSelectedIds([]);
      setOpenFolderId(null);
      showToast(`Pick destination folder to Move ${ids.length} item${ids.length > 1 ? 's' : ''}`);
    },
    [showToast]
  );

  const startCopySelection = useCallback(
    (ids: string[]) => {
      setMoveClipboardIds(ids);
      setClipboardMode('copy');
      setSelectedIds([]);
      setOpenFolderId(null);
      showToast(`Pick destination folder to Copy ${ids.length} item${ids.length > 1 ? 's' : ''}`);
    },
    [showToast]
  );

  const cancelMoveSelection = useCallback(() => {
    setMoveClipboardIds([]);
    setClipboardMode(null);
  }, []);

  const executeMoveHere = useCallback(
    async (
      targetFolderId: string,
      targetFolderName: string,
      targetParentGroup: string,
      targetIsSystem: boolean,
      targetDirPath?: string
    ) => {
      if (moveClipboardIds.length === 0) return;
      const mode = clipboardMode || 'move';
      const idSet = new Set(moveClipboardIds);
      const selectedItems = items.filter((m) => idSet.has(m.id));

      if (isNativeAndroid() && targetDirPath) {
        const paths = selectedItems.map((m) => m.filePath).filter((p): p is string => Boolean(p));
        if (paths.length > 0) {
          if (mode === 'copy') await copyNativeFiles(paths, targetDirPath).catch(() => 0);
          else await moveNativeFiles(paths, targetDirPath).catch(() => 0);
        }
      }

      if (mode === 'copy') {
        const now = Date.now();
        const clones: MediaItem[] = selectedItems.map((m, idx) => ({
          ...m,
          id: `copy_${now}_${idx}_${Math.random().toString(36).slice(2, 6)}`,
          folderId: targetFolderId,
          folderName: targetFolderName,
          parentGroup: targetParentGroup,
          isSystemFolder: targetIsSystem,
          relativePath: targetIsSystem
            ? `${targetFolderName}/${m.name}`
            : `${targetParentGroup}/${targetFolderName}/${m.name}`,
          filePath: targetDirPath ? `${targetDirPath}/${m.name}` : m.filePath,
          dateAdded: now,
          dateModified: now,
        }));
        setItems((prev) => [...clones, ...prev]);
        await saveMediaItemsBulk(clones);
        showToast(`Copied ${clones.length} file${clones.length > 1 ? 's' : ''} to ${targetFolderName}`);
      } else {
        const updatedList: MediaItem[] = [];
        setItems((prev) =>
          prev.map((m) => {
            if (!idSet.has(m.id)) return m;
            const next: MediaItem = {
              ...m,
              folderId: targetFolderId,
              folderName: targetFolderName,
              parentGroup: targetParentGroup,
              isSystemFolder: targetIsSystem,
              relativePath: targetIsSystem
                ? `${targetFolderName}/${m.name}`
                : `${targetParentGroup}/${targetFolderName}/${m.name}`,
              filePath: targetDirPath ? `${targetDirPath}/${m.name}` : m.filePath,
            };
            updatedList.push(next);
            return next;
          })
        );
        await saveMediaItemsBulk(updatedList);
        showToast(`Moved ${updatedList.length} file${updatedList.length > 1 ? 's' : ''} to ${targetFolderName}`);
      }

      setMoveClipboardIds([]);
      setClipboardMode(null);
    },
    [moveClipboardIds, clipboardMode, items, showToast]
  );

  const toggleFolderHidden = useCallback(
    async (folderId: string) => {
      const exists = settings.hiddenFolders.includes(folderId);
      const next = exists
        ? settings.hiddenFolders.filter((id) => id !== folderId)
        : [...settings.hiddenFolders, folderId];
      if (isNativeAndroid()) {
        const sample = items.find((m) => m.folderId === folderId);
        if (sample) {
          await nativeCreateNomedia(sample.relativePath, !exists).catch(() => {});
        }
      }
      await updateSettings({ hiddenFolders: next });
    },
    [settings.hiddenFolders, items, updateSettings]
  );

  const moveParentGroup = useCallback(
    async (groupName: string, direction: 'up' | 'down') => {
      const currentGroups = organizedFolders.localGroups.map((g) => g.groupName);
      const idx = currentGroups.indexOf(groupName);
      if (idx === -1) return;
      const swapIdx = direction === 'up' ? idx - 1 : idx + 1;
      if (swapIdx < 0 || swapIdx >= currentGroups.length) return;
      const copy = [...currentGroups];
      [copy[idx], copy[swapIdx]] = [copy[swapIdx], copy[idx]];
      await updateSettings({ parentGroupOrder: copy });
    },
    [organizedFolders.localGroups, updateSettings]
  );

  const reorderHorizontalFolders = useCallback(
    async (newOrder: string[]) => {
      await updateSettings({ horizontalFolderOrder: newOrder });
    },
    [updateSettings]
  );

  const addRecentSearch = useCallback(
    async (query: string) => {
      const trimmed = query.trim();
      if (!trimmed) return;
      const filtered = settings.recentSearches.filter(
        (s) => s.toLowerCase() !== trimmed.toLowerCase()
      );
      await updateSettings({ recentSearches: [trimmed, ...filtered].slice(0, 8) });
    },
    [settings.recentSearches, updateSettings]
  );

  const clearRecentSearches = useCallback(async () => {
    await updateSettings({ recentSearches: [] });
  }, [updateSettings]);

  const createPlaylist = useCallback(
    async (name: string, initialIds: string[] = []) => {
      const trimmed = name.trim();
      if (!trimmed) return;
      const pl: Playlist = {
        id: `pl_${Date.now()}`,
        name: trimmed,
        itemIds: initialIds,
        createdAt: Date.now(),
      };
      setPlaylists((prev) => [...prev, pl]);
      await savePlaylistToDb(pl);
      showToast(`Created playlist "${trimmed}"`);
    },
    [showToast]
  );

  const renamePlaylist = useCallback(async (id: string, name: string) => {
    const trimmed = name.trim();
    if (!trimmed) return;
    let updated: Playlist | null = null;
    setPlaylists((prev) =>
      prev.map((p) => {
        if (p.id !== id) return p;
        updated = { ...p, name: trimmed };
        return updated;
      })
    );
    if (updated) await savePlaylistToDb(updated);
  }, []);

  const deletePlaylist = useCallback(
    async (id: string) => {
      setPlaylists((prev) => prev.filter((p) => p.id !== id));
      await deletePlaylistFromDb(id);
      showToast('Playlist deleted');
    },
    [showToast]
  );

  const addItemsToPlaylist = useCallback(
    async (playlistId: string, itemIds: string[]) => {
      let updated: Playlist | null = null;
      setPlaylists((prev) =>
        prev.map((p) => {
          if (p.id !== playlistId) return p;
          const merged = Array.from(new Set([...p.itemIds, ...itemIds]));
          updated = { ...p, itemIds: merged };
          return updated;
        })
      );
      if (updated) {
        await savePlaylistToDb(updated);
        showToast('Added to playlist');
      }
    },
    [showToast]
  );

  const removeItemFromPlaylist = useCallback(async (playlistId: string, itemId: string) => {
    let updated: Playlist | null = null;
    setPlaylists((prev) =>
      prev.map((p) => {
        if (p.id !== playlistId) return p;
        updated = { ...p, itemIds: p.itemIds.filter((id) => id !== itemId) };
        return updated;
      })
    );
    if (updated) await savePlaylistToDb(updated);
  }, []);

  const reorderPlaylistItems = useCallback(
    async (playlistId: string, fromIdx: number, toIdx: number) => {
      let updated: Playlist | null = null;
      setPlaylists((prev) =>
        prev.map((p) => {
          if (p.id !== playlistId) return p;
          if (
            fromIdx < 0 ||
            fromIdx >= p.itemIds.length ||
            toIdx < 0 ||
            toIdx >= p.itemIds.length
          ) {
            return p;
          }
          const copy = [...p.itemIds];
          const [moved] = copy.splice(fromIdx, 1);
          copy.splice(toIdx, 0, moved);
          updated = { ...p, itemIds: copy };
          return updated;
        })
      );
      if (updated) await savePlaylistToDb(updated);
    },
    []
  );

  const addBookmark = useCallback(
    async (mediaId: string, positionMs: number, label: string) => {
      const bm: VideoBookmark = {
        id: `bm_${Date.now()}`,
        mediaId,
        positionMs,
        label: label.trim() || 'Bookmark',
        createdAt: Date.now(),
      };
      setBookmarks((prev) => [...prev, bm]);
      await saveBookmarkToDb(bm);
      showToast('Bookmark saved');
    },
    [showToast]
  );

  const removeBookmark = useCallback(async (bookmarkId: string) => {
    setBookmarks((prev) => prev.filter((b) => b.id !== bookmarkId));
    await deleteBookmarkFromDb(bookmarkId);
  }, []);

  // 6-Digit PIN Private Safe
  const setVaultPin = useCallback(
    async (pin: string) => {
      const salt = Array.from(crypto.getRandomValues(new Uint8Array(16)))
        .map((b) => b.toString(16).padStart(2, '0'))
        .join('');
      const hash = await hashPinWithSalt(pin, salt, 'DOOM_VAULT');
      await updateSettings({
        pinHash: hash,
        pinSalt: salt,
        pinFailedAttempts: 0,
        pinLockedUntilMs: 0,
      });
      setVaultUnlocked(true);
      showToast('Private Safe 6-PIN configured');
    },
    [updateSettings, showToast]
  );

  const verifyVaultPin = useCallback(
    async (pin: string) => {
      const now = Date.now();
      if (settings.pinLockedUntilMs > now) {
        return { ok: false, waitSeconds: Math.ceil((settings.pinLockedUntilMs - now) / 1000) };
      }
      if (!settings.pinHash || !settings.pinSalt) return { ok: false };
      const ok = await verifySaltedPinHash(pin, settings.pinSalt, settings.pinHash);
      if (ok) {
        setVaultUnlocked(true);
        await updateSettings({ pinFailedAttempts: 0, pinLockedUntilMs: 0 });
        return { ok: true };
      }
      const attempts = settings.pinFailedAttempts + 1;
      const lockedUntil = attempts >= 5 ? now + 30000 : 0;
      await updateSettings({ pinFailedAttempts: attempts, pinLockedUntilMs: lockedUntil });
      return { ok: false, waitSeconds: lockedUntil ? 30 : undefined };
    },
    [settings, updateSettings]
  );

  const lockVault = useCallback(() => {
    setVaultUnlocked(false);
  }, []);

  const clearCache = useCallback(async () => {
    clearThumbOverrides();
    await clearThumbnailCache();
    showToast('Thumbnail cache cleared');
  }, [showToast]);

  const setAppLockPin = useCallback(
    async (pin: string) => {
      const salt = Array.from(crypto.getRandomValues(new Uint8Array(16)))
        .map((b) => b.toString(16).padStart(2, '0'))
        .join('');
      const hash = await hashPinWithSalt(pin, salt, 'DOOM_VAULT');
      await updateSettings({
        appLockEnabled: true,
        appLockPinHash: hash,
        appLockPinSalt: salt,
      });
      setAppLocked(false);
      showToast('App Lock enabled');
    },
    [updateSettings, showToast]
  );

  const verifyAppLockPin = useCallback(
    async (pin: string) => {
      if (!settings.appLockPinHash || !settings.appLockPinSalt) return true;
      const ok = await verifySaltedPinHash(pin, settings.appLockPinSalt, settings.appLockPinHash);
      if (ok) {
        setAppLocked(false);
        return true;
      }
      return false;
    },
    [settings.appLockPinHash, settings.appLockPinSalt]
  );

  const disableAppLock = useCallback(async () => {
    await updateSettings({
      appLockEnabled: false,
      appLockPinHash: null,
      appLockPinSalt: null,
    });
    setAppLocked(false);
    showToast('App Lock disabled');
  }, [updateSettings, showToast]);

  const lockAppNow = useCallback(() => {
    if (settings.appLockEnabled && settings.appLockPinHash) {
      setAppLocked(true);
    }
  }, [settings.appLockEnabled, settings.appLockPinHash]);

  const triggerPipMode = useCallback(async () => {
    if (isNativeAndroid()) {
      const ok = await nativeEnterPip().catch(() => false);
      if (ok) return;
    }
    const videoEl = document.querySelector('video');
    if (videoEl && 'requestPictureInPicture' in videoEl) {
      try {
        await (videoEl as HTMLVideoElement).requestPictureInPicture();
        return;
      } catch {
        // fallback below
      }
    }
    closePlayerToMini();
    showToast('Switched to MiniPlayer');
  }, [closePlayerToMini, showToast]);

  const value: EdithContextValue = {
    items,
    playlists,
    bookmarks,
    settings,
    isLoading,
    isImporting,
    nativeAndroid,
    nativePermission,
    storageVolumes,
    allFilesAccess,
    refreshStorageVolumes,
    requestAllFilesPermission,
    activeTab,
    setActiveTab,
    topZoneSection,
    setTopZoneSection,
    searchOpen,
    setSearchOpen,
    librarySection,
    setLibrarySection,
    openFolderId,
    setOpenFolderId,
    openTrashView,
    setOpenTrashView,
    settingsOpen,
    setSettingsOpen,
    equalizerOpen,
    setEqualizerOpen,
    duplicatesOpen,
    setDuplicatesOpen,
    storageOpen,
    setStorageOpen,
    playerInfoOpen,
    setPlayerInfoOpen,
    playerQuickPanelOpen,
    setPlayerQuickPanelOpen,
    handleBackAction,
    appLocked,
    setAppLockPin,
    verifyAppLockPin,
    disableAppLock,
    lockAppNow,
    resolveMediaUrl,
    getCachedUrl,
    requestThumbForItem,
    selectedIds,
    isSelecting: selectedIds.length > 0,
    toggleSelectId,
    setSelectedIdsList,
    clearSelection,
    moveClipboardIds,
    clipboardMode,
    startMoveSelection,
    startCopySelection,
    cancelMoveSelection,
    executeMoveHere,
    requestNativePermissions,
    scanDeviceLibrary,
    importDirectory,
    importFiles,
    seedTestLibrary,
    toggleFavorite,
    moveToTrash,
    restoreFromTrash,
    deletePermanently,
    moveToVault,
    restoreFromVault,
    renameItem,
    savePosition,
    clearWatchHistory,
    shareMediaItems,
    setAsWallpaper,
    openBatterySettingsGuide,
    toggleFolderHidden,
    moveParentGroup,
    reorderHorizontalFolders,
    addRecentSearch,
    clearRecentSearches,
    createPlaylist,
    renamePlaylist,
    deletePlaylist,
    addItemsToPlaylist,
    removeItemFromPlaylist,
    reorderPlaylistItems,
    addBookmark,
    removeBookmark,
    updateSettings,
    updateEqualizer,
    setVaultPin,
    verifyVaultPin,
    vaultUnlocked,
    lockVault,
    clearCache,
    playbackQueue,
    queueIndex,
    activeMedia,
    viewerOpen,
    isPlaying,
    playbackTimeMs,
    playbackDurationMs,
    volume,
    brightness,
    sleepTimerEndsAt,
    backgroundSeekRequest,
    audioElementRef,
    openMediaInPlayer,
    closePlayerToMini,
    reopenFromMiniPlayer,
    stopAndClearPlayback,
    togglePlayPause,
    setPlayingState: setIsPlaying,
    nextTrack,
    prevTrack,
    jumpToQueueIndex,
    seekAudioToMs,
    setVolume,
    setBrightness,
    setPlaybackProgress,
    setSleepTimerMinutes,
    triggerPipMode,
    organizedFolders,
    toasts,
    showToast,
  };

  return (
    <EdithContext.Provider value={value}>
      {children}
      <audio
        ref={audioElementRef}
        onTimeUpdate={(e) => {
          const el = e.currentTarget;
          const ms = Math.round(el.currentTime * 1000);
          const dur = Math.round((el.duration || 0) * 1000);
          setPlaybackProgress(ms, dur);
        }}
        onEnded={() => nextTrack(true)}
        className="hidden"
      />
    </EdithContext.Provider>
  );
};

export function useEdith() {
  const ctx = useContext(EdithContext);
  if (!ctx) throw new Error('useEdith must be used inside EdithProvider');
  return ctx;
}
