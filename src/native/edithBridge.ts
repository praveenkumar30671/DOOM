import {
  DirectoryEntry,
  LockScreenMediaMode,
  MediaItem,
  OrientationPreference,
  RepeatMode,
  StorageVolumeInfo,
} from '../types/media';

export interface NativePermissionStatus {
  granted: boolean;
  partial: boolean;
  imagesGranted: boolean;
  videoGranted: boolean;
  audioGranted: boolean;
  notificationsGranted: boolean;
  allFilesAccess?: boolean;
  platform: 'android' | 'web';
}

export interface NativeScanResult {
  available: boolean;
  items: MediaItem[];
  permissionStatus?: NativePermissionStatus;
}

export interface NativeActionResult {
  nativeHandled: boolean;
  ok: boolean;
  message?: string;
}

interface CapacitorGlobal {
  isNativePlatform?: () => boolean;
  getPlatform?: () => string;
  convertFileSrc?: (path: string) => string;
  Plugins?: {
    App?: {
      addListener?: (
        eventName: 'backButton' | 'appStateChange',
        cb: (data: { canGoBack?: boolean; isActive?: boolean }) => void
      ) => Promise<{ remove: () => void }> | { remove: () => void };
      exitApp?: () => Promise<void>;
    };
    EdithMedia?: {
      checkPermissions: () => Promise<NativePermissionStatus>;
      requestPermissions: () => Promise<NativePermissionStatus>;
      requestAllFilesAccess?: () => Promise<{ ok: boolean }>;
      scanMediaStore: () => Promise<{ items: MediaItem[] }>;
      getThumbnails?: (opts: {
        requests: Array<{ id: string; uri: string; mediaType: string }>;
      }) => Promise<{ results: Array<{ id: string; thumbFileUri: string }> }>;
      getStorageVolumes?: () => Promise<{
        volumes: StorageVolumeInfo[];
        allFilesAccess: boolean;
      }>;
      listDirectory?: (opts: { path: string }) => Promise<{
        ok: boolean;
        path: string;
        entries: DirectoryEntry[];
        message?: string;
      }>;
      createDirectory?: (opts: { parentPath: string; name: string }) => Promise<{ ok: boolean; path?: string }>;
      copyFiles?: (opts: { paths: string[]; targetDir: string }) => Promise<{ ok: boolean; count: number }>;
      moveFiles?: (opts: { paths: string[]; targetDir: string }) => Promise<{ ok: boolean; count: number }>;
      readFileText?: (opts: { uri?: string; filePath?: string }) => Promise<{ ok: boolean; text: string }>;
      renderPdfPage?: (opts: {
        uri?: string;
        filePath?: string;
        pageIndex: number;
      }) => Promise<{
        ok: boolean;
        pageCount?: number;
        pageIndex?: number;
        pageUri?: string;
        message?: string;
      }>;
      setScreenOrientation?: (opts: { mode: OrientationPreference }) => Promise<{ ok: boolean }>;
      pickSafFolder: () => Promise<{ items: MediaItem[]; folderUri: string }>;
      trashMedia: (opts: { uris: string[] }) => Promise<{ ok: boolean; count: number; message?: string }>;
      restoreMedia: (opts: { uris: string[] }) => Promise<{ ok: boolean; count: number; message?: string }>;
      deletePermanently: (opts: { uris: string[] }) => Promise<{ ok: boolean; count: number; message?: string }>;
      renameMedia: (opts: { uri: string; newName: string }) => Promise<{ ok: boolean; newUri?: string; message?: string }>;
      moveMedia?: (opts: { uris: string[]; targetRelativePath: string }) => Promise<{ ok: boolean; message?: string }>;
      createNomedia: (opts: { relativePath: string; hide: boolean }) => Promise<{ ok: boolean; message?: string }>;
      shareMedia: (opts: { uris: string[]; mimeTypes: string[]; title?: string }) => Promise<{ ok: boolean }>;
      setWallpaper: (opts: { uri: string }) => Promise<{ ok: boolean; message?: string }>;
      openSystemStorageSettings?: () => Promise<void>;
      openColorOsBatterySettings: () => Promise<void>;
      addListener?: (
        eventName: 'mediaChanged',
        cb: (data: { timestamp: number }) => void
      ) => Promise<{ remove: () => void }> | { remove: () => void };
    };
    EdithPlayback?: {
      setQueue: (opts: {
        items: Array<{
          id: string;
          uri: string;
          title: string;
          artist?: string;
          mediaType: string;
          thumbFileUri?: string;
        }>;
        startIndex: number;
        startPositionMs: number;
        continueVideoAudioLocked: boolean;
        lockScreenMode: LockScreenMediaMode;
      }) => Promise<void>;
      updatePlaybackState?: (opts: {
        activeId?: string;
        mediaType?: string;
        isPlaying?: boolean;
        positionMs?: number;
        speed?: number;
        continueVideoAudioLocked?: boolean;
        lockScreenMode?: LockScreenMediaMode;
      }) => Promise<void>;
      play: () => Promise<void>;
      pause: () => Promise<void>;
      stopPlayback?: () => Promise<void>;
      seekTo: (opts: { positionMs: number }) => Promise<void>;
      next: () => Promise<void>;
      prev: () => Promise<void>;
      setSpeed: (opts: { speed: number }) => Promise<void>;
      setRepeatMode: (opts: { mode: RepeatMode }) => Promise<void>;
      setShuffle: (opts: { enabled: boolean }) => Promise<void>;
      setEqualizer?: (opts: { enabled: boolean; bands: number[] }) => Promise<void>;
      setWindowBrightness: (opts: { value: number }) => Promise<void>;
      setSystemVolume: (opts: { value: number }) => Promise<void>;
      enterPip: () => Promise<{ ok: boolean }>;
      getCurrentState: () => Promise<{
        activeId?: string;
        queueIndex?: number;
        isPlaying?: boolean;
        positionMs?: number;
      }>;
      addListener?: (
        eventName: 'playbackSync',
        cb: (state: {
          activeId: string;
          queueIndex: number;
          isPlaying: boolean;
          positionMs: number;
          returnedFromBackground?: boolean;
        }) => void
      ) => Promise<{ remove: () => void }> | { remove: () => void };
    };
    EdithVault?: {
      isConfigured: () => Promise<{ configured: boolean }>;
      encryptAndStore: (opts: { uris: string[]; pin: string }) => Promise<{ ok: boolean; vaultedItems?: MediaItem[]; message?: string }>;
      unlockAndList: (opts: { pin: string }) => Promise<{ ok: boolean; items?: MediaItem[]; waitSeconds?: number }>;
      restoreFromVault: (opts: { ids: string[]; pin: string }) => Promise<{ ok: boolean; count: number }>;
      lockVault: () => Promise<void>;
    };
  };
}

function getCap(): CapacitorGlobal | undefined {
  return (window as unknown as { Capacitor?: CapacitorGlobal }).Capacitor;
}

export function isNativeAndroid(): boolean {
  const cap = getCap();
  return Boolean(cap?.isNativePlatform?.() && cap?.getPlatform?.() === 'android');
}

export function convertNativeUriToWebSrc(uri?: string): string | undefined {
  if (!uri) return undefined;
  const convert = getCap()?.convertFileSrc;
  if (convert && (uri.startsWith('file://') || uri.startsWith('/'))) {
    return convert(uri);
  }
  return uri;
}

export function buildNativeMediaStreamUrl(
  uriOrPath?: string,
  mimeType?: string
): string | undefined {
  if (!uriOrPath) return undefined;
  if (!isNativeAndroid()) {
    return convertNativeUriToWebSrc(uriOrPath);
  }
  const origin =
    typeof window !== 'undefined' && window.location?.origin
      ? window.location.origin
      : 'http://localhost';
  return `${origin}/_doom_content_?uri=${encodeURIComponent(uriOrPath)}&mime=${encodeURIComponent(
    mimeType || ''
  )}`;
}

export async function checkNativeMediaPermissions(): Promise<NativePermissionStatus> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin) {
    return {
      granted: true,
      partial: false,
      imagesGranted: true,
      videoGranted: true,
      audioGranted: true,
      notificationsGranted: true,
      allFilesAccess: true,
      platform: 'web',
    };
  }
  return plugin.checkPermissions();
}

export async function requestNativeMediaPermissions(): Promise<NativePermissionStatus> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin) return checkNativeMediaPermissions();
  return plugin.requestPermissions();
}

export async function requestNativeAllFilesAccess(): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.requestAllFilesAccess) return false;
  const res = await plugin.requestAllFilesAccess();
  return Boolean(res?.ok);
}

export async function scanNativeMediaStore(): Promise<NativeScanResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin) return { available: false, items: [] };
  const perm = await plugin.checkPermissions();
  if (!perm.granted && !perm.partial) {
    return { available: true, items: [], permissionStatus: perm };
  }
  const res = await plugin.scanMediaStore();
  return {
    available: true,
    items: (res.items || []).map((item) => ({
      ...item,
      sourceKind: 'native',
      thumbFileUri: item.thumbFileUri ? convertNativeUriToWebSrc(item.thumbFileUri) : undefined,
      objectUrl:
        buildNativeMediaStreamUrl(item.contentUri || item.filePath, item.mimeType) ||
        convertNativeUriToWebSrc(item.filePath || item.objectUrl),
    })),
    permissionStatus: perm,
  };
}

export async function fetchNativeThumbnailsBatch(
  requests: Array<{ id: string; uri: string; mediaType: string }>
): Promise<Array<{ id: string; thumbSrc: string }>> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.getThumbnails || requests.length === 0) return [];
  try {
    const res = await plugin.getThumbnails({ requests });
    return (res.results || [])
      .map((r) => ({
        id: r.id,
        thumbSrc: convertNativeUriToWebSrc(r.thumbFileUri) || '',
      }))
      .filter((r) => Boolean(r.thumbSrc));
  } catch {
    return [];
  }
}

export async function getNativeStorageVolumes(): Promise<{
  available: boolean;
  volumes: StorageVolumeInfo[];
  allFilesAccess: boolean;
}> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.getStorageVolumes) {
    return { available: false, volumes: [], allFilesAccess: false };
  }
  const res = await plugin.getStorageVolumes();
  return {
    available: true,
    volumes: res.volumes || [],
    allFilesAccess: Boolean(res.allFilesAccess),
  };
}

export async function listNativeDirectory(path: string): Promise<{
  ok: boolean;
  path: string;
  entries: DirectoryEntry[];
  message?: string;
}> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.listDirectory) {
    return { ok: false, path, entries: [] };
  }
  return plugin.listDirectory({ path });
}

export async function createNativeDirectory(parentPath: string, name: string): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.createDirectory) return false;
  const res = await plugin.createDirectory({ parentPath, name });
  return Boolean(res?.ok);
}

export async function copyNativeFiles(paths: string[], targetDir: string): Promise<number> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.copyFiles || paths.length === 0) return 0;
  const res = await plugin.copyFiles({ paths, targetDir });
  return res?.count || 0;
}

export async function moveNativeFiles(paths: string[], targetDir: string): Promise<number> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.moveFiles || paths.length === 0) return 0;
  const res = await plugin.moveFiles({ paths, targetDir });
  return res?.count || 0;
}

export async function readNativeFileText(item: MediaItem): Promise<string | null> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.readFileText) return null;
  const res = await plugin.readFileText({
    uri: item.contentUri,
    filePath: item.filePath,
  });
  return res.ok ? res.text : null;
}

export async function renderNativePdfPage(
  item: MediaItem,
  pageIndex: number
): Promise<{ ok: boolean; pageCount: number; pageIndex: number; pageUrl?: string }> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.renderPdfPage) return { ok: false, pageCount: 0, pageIndex: 0 };
  const res = await plugin.renderPdfPage({
    uri: item.contentUri,
    filePath: item.filePath,
    pageIndex,
  });
  return {
    ok: Boolean(res.ok),
    pageCount: res.pageCount || 0,
    pageIndex: res.pageIndex || 0,
    pageUrl: res.pageUri ? convertNativeUriToWebSrc(res.pageUri) : undefined,
  };
}

export async function setNativeScreenOrientation(mode: OrientationPreference): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin?.setScreenOrientation) return;
  await plugin.setScreenOrientation({ mode }).catch(() => {});
}

export async function pickNativeSafFolder(): Promise<{ available: boolean; items: MediaItem[] }> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin) return { available: false, items: [] };
  const res = await plugin.pickSafFolder();
  return {
    available: true,
    items: (res.items || []).map((item) => ({
      ...item,
      sourceKind: 'saf',
      objectUrl: buildNativeMediaStreamUrl(item.contentUri, item.mimeType),
    })),
  };
}

export async function nativeTrashItems(items: MediaItem[]): Promise<NativeActionResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  const uris = items.map((i) => i.contentUri).filter((u): u is string => Boolean(u));
  if (!plugin || uris.length === 0) return { nativeHandled: false, ok: false };
  const res = await plugin.trashMedia({ uris });
  return { nativeHandled: true, ok: res.ok, message: res.message };
}

export async function nativeRestoreItems(items: MediaItem[]): Promise<NativeActionResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  const uris = items.map((i) => i.contentUri).filter((u): u is string => Boolean(u));
  if (!plugin || uris.length === 0) return { nativeHandled: false, ok: false };
  const res = await plugin.restoreMedia({ uris });
  return { nativeHandled: true, ok: res.ok, message: res.message };
}

export async function nativeDeletePermanentItems(items: MediaItem[]): Promise<NativeActionResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  const uris = items.map((i) => i.contentUri).filter((u): u is string => Boolean(u));
  if (!plugin || uris.length === 0) return { nativeHandled: false, ok: false };
  const res = await plugin.deletePermanently({ uris });
  return { nativeHandled: true, ok: res.ok, message: res.message };
}

export async function nativeRenameMedia(
  item: MediaItem,
  newName: string
): Promise<NativeActionResult & { newUri?: string }> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin || !item.contentUri) return { nativeHandled: false, ok: false };
  const res = await plugin.renameMedia({ uri: item.contentUri, newName });
  return { nativeHandled: true, ok: res.ok, newUri: res.newUri, message: res.message };
}

export async function nativeShareMedia(items: MediaItem[], title?: string): Promise<NativeActionResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  const uris = items.map((i) => i.contentUri).filter((u): u is string => Boolean(u));
  if (!plugin || uris.length === 0) return { nativeHandled: false, ok: false };
  const res = await plugin.shareMedia({
    uris,
    mimeTypes: items.map((i) => i.mimeType || '*/*'),
    title,
  });
  return { nativeHandled: true, ok: res.ok };
}

export async function nativeSetWallpaper(item: MediaItem): Promise<NativeActionResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin || !item.contentUri) return { nativeHandled: false, ok: false };
  const res = await plugin.setWallpaper({ uri: item.contentUri });
  return { nativeHandled: true, ok: res.ok, message: res.message };
}

export async function nativeCreateNomedia(relativePath: string, hide: boolean): Promise<NativeActionResult> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin) return { nativeHandled: false, ok: false };
  const res = await plugin.createNomedia({ relativePath, hide });
  return { nativeHandled: true, ok: res.ok, message: res.message };
}

export async function nativeEnterPip(): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  if (!plugin) return false;
  const res = await plugin.enterPip();
  return Boolean(res?.ok);
}

export async function nativeSetWindowBrightness(value: number): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  if (!plugin) return false;
  await plugin.setWindowBrightness({ value });
  return true;
}

export async function nativeSetSystemVolume(value: number): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  if (!plugin) return false;
  await plugin.setSystemVolume({ value });
  return true;
}

export async function nativeOpenColorOsBatterySettings(): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithMedia;
  if (!plugin) return false;
  await plugin.openColorOsBatterySettings();
  return true;
}

export async function nativeSyncPlaybackQueue(
  queue: MediaItem[],
  startIndex: number,
  startPositionMs: number,
  continueVideoAudioLocked: boolean,
  lockScreenMode: LockScreenMediaMode
): Promise<boolean> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  if (!plugin) return false;
  await plugin.setQueue({
    items: queue.map((m) => ({
      id: m.id,
      uri: m.contentUri || m.filePath || m.objectUrl || '',
      title: m.name.replace(/\.[^.]+$/, ''),
      artist: m.artist || m.folderName,
      mediaType: m.mediaType,
      thumbFileUri: m.thumbFileUri,
    })),
    startIndex,
    startPositionMs,
    continueVideoAudioLocked,
    lockScreenMode,
  });
  return true;
}

export async function nativeUpdatePlaybackState(opts: {
  activeId?: string;
  mediaType?: string;
  isPlaying?: boolean;
  positionMs?: number;
  speed?: number;
  continueVideoAudioLocked?: boolean;
  lockScreenMode?: LockScreenMediaMode;
}): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  if (!plugin?.updatePlaybackState) return;
  await plugin.updatePlaybackState(opts).catch(() => {});
}

export async function nativePausePlayback(): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  await plugin?.pause?.().catch(() => {});
}

export async function nativeStopPlayback(): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  await plugin?.stopPlayback?.().catch(() => {});
}

export async function nativeSetPlaybackSpeed(speed: number): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  await plugin?.setSpeed?.({ speed }).catch(() => {});
}

export async function nativeSetPlaybackRepeatMode(mode: RepeatMode): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  await plugin?.setRepeatMode?.({ mode }).catch(() => {});
}

export async function nativeSetPlaybackShuffle(enabled: boolean): Promise<void> {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  await plugin?.setShuffle?.({ enabled }).catch(() => {});
}

export function registerNativeMediaChangeListener(onChange: () => void): () => void {
  const plugin = getCap()?.Plugins?.EdithMedia;
  let removed = false;
  let handle: { remove: () => void } | null = null;
  if (plugin?.addListener) {
    const maybe = plugin.addListener('mediaChanged', () => onChange());
    if (maybe && typeof (maybe as Promise<{ remove: () => void }>).then === 'function') {
      (maybe as Promise<{ remove: () => void }>).then((h) => {
        if (removed) h.remove();
        else handle = h;
      });
    } else {
      handle = maybe as { remove: () => void };
    }
  }
  return () => {
    removed = true;
    handle?.remove();
  };
}

export function registerNativePlaybackSyncListener(
  onSync: (state: {
    activeId: string;
    queueIndex: number;
    isPlaying: boolean;
    positionMs: number;
    returnedFromBackground?: boolean;
  }) => void
): () => void {
  const plugin = getCap()?.Plugins?.EdithPlayback;
  let removed = false;
  let handle: { remove: () => void } | null = null;
  if (plugin?.addListener) {
    const maybe = plugin.addListener('playbackSync', onSync);
    if (maybe && typeof (maybe as Promise<{ remove: () => void }>).then === 'function') {
      (maybe as Promise<{ remove: () => void }>).then((h) => {
        if (removed) h.remove();
        else handle = h;
      });
    } else {
      handle = maybe as { remove: () => void };
    }
  }
  return () => {
    removed = true;
    handle?.remove();
  };
}

export function registerAndroidHardwareBackHandler(handler: () => boolean): () => void {
  const appPlugin = getCap()?.Plugins?.App;
  let removed = false;
  let nativeHandle: { remove: () => void } | null = null;

  if (appPlugin?.addListener) {
    const maybePromise = appPlugin.addListener('backButton', () => {
      const consumed = handler();
      if (!consumed) {
        appPlugin.exitApp?.();
      }
    });
    if (maybePromise && typeof (maybePromise as Promise<{ remove: () => void }>).then === 'function') {
      (maybePromise as Promise<{ remove: () => void }>).then((h) => {
        if (removed) h.remove();
        else nativeHandle = h;
      });
    } else {
      nativeHandle = maybePromise as { remove: () => void };
    }
  }

  return () => {
    removed = true;
    nativeHandle?.remove();
  };
}

export function registerAppLifecyclePauseHandler(onBackground: () => void, onResume: () => void): () => void {
  const appPlugin = getCap()?.Plugins?.App;
  let removed = false;
  let nativeHandle: { remove: () => void } | null = null;

  if (appPlugin?.addListener) {
    const maybePromise = appPlugin.addListener('appStateChange', ({ isActive }) => {
      if (isActive === false) onBackground();
      else if (isActive === true) onResume();
    });
    if (maybePromise && typeof (maybePromise as Promise<{ remove: () => void }>).then === 'function') {
      (maybePromise as Promise<{ remove: () => void }>).then((h) => {
        if (removed) h.remove();
        else nativeHandle = h;
      });
    } else {
      nativeHandle = maybePromise as { remove: () => void };
    }
  }

  return () => {
    removed = true;
    nativeHandle?.remove();
  };
}
