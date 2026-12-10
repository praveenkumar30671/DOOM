export type MediaType =
  | 'image'
  | 'video'
  | 'audio'
  | 'document'
  | 'code'
  | 'apk'
  | 'archive';

export type ThemeMode = 'light' | 'dark' | 'darkblue';

export type HomeLayout = 'grid' | 'list' | 'filemanager';

export type TopZoneFilter =
  | 'all'
  | 'recent'
  | 'favorites'
  | 'continue'
  | 'playlists'
  | 'protected';

export type TilePreviewStyle = 'single' | 'collage2x2';

export type LockScreenMediaMode = 'both' | 'audio' | 'video';

export type OrientationPreference = 'auto' | 'portrait' | 'landscape';

export type HomeTab = 'albums' | 'photos' | 'search' | 'library';

export type LibrarySection = 'overview' | 'playlists' | 'history' | 'docs' | 'vault';

export type HorizontalFilter = 'all' | 'recent' | 'favorites' | 'continue';

export type PlayerNavMode = 'vertical' | 'horizontal';

export type LongPressMode = 'speed2x' | 'quickpanel';

export type AspectRatioMode = 'fit' | 'fill' | 'stretch' | 'original' | 'crop' | '16:9' | '4:3';

export type RepeatMode = 'off' | 'one' | 'all';

export type SortOption =
  | 'dateModifiedDesc'
  | 'dateModifiedAsc'
  | 'dateAddedDesc'
  | 'dateAddedAsc'
  | 'nameAsc'
  | 'nameDesc'
  | 'sizeDesc'
  | 'sizeAsc'
  | 'durationDesc';

export type TimelineTypeFilter = 'all' | 'image' | 'video' | 'audio';

export type MediaSourceKind = 'native' | 'saf' | 'indexeddb' | 'demo';

export interface MediaExifInfo {
  cameraMake?: string;
  cameraModel?: string;
  dateTaken?: string;
  orientation?: number;
}

export interface StorageVolumeInfo {
  id: string;
  name: string;
  kind: 'internal' | 'sdcard' | 'otg';
  path: string;
  totalBytes: number;
  freeBytes: number;
  usedBytes: number;
}

export interface DirectoryEntry {
  name: string;
  path: string;
  isDirectory: boolean;
  sizeBytes: number;
  dateModified: number;
  childCount: number;
  mediaType: string;
}

export interface MediaItem {
  id: string;
  name: string;
  mimeType: string;
  mediaType: MediaType;
  folderId: string;
  folderName: string;
  parentGroup: string;
  isSystemFolder: boolean;
  relativePath: string;
  filePath?: string;
  sizeBytes: number;
  durationMs: number;
  width: number;
  height: number;
  dateAdded: number;
  dateModified: number;
  lastPositionMs: number;
  lastPlayedAt: number;
  isFavorite: boolean;
  isTrashed: boolean;
  trashedAtMs: number | null;
  expiresAtMs: number | null;
  isVaulted: boolean;
  contentHash?: string;
  thumbnailDataUrl?: string;
  thumbFileUri?: string;
  blobId?: string;
  objectUrl?: string;
  contentUri?: string;
  sourceKind?: MediaSourceKind;
  artist?: string;
  album?: string;
  fps?: number;
  videoCodec?: string;
  audioCodec?: string;
  exif?: MediaExifInfo;
}

export interface FolderSummary {
  id: string;
  name: string;
  parentGroup: string;
  isSystemFolder: boolean;
  isHidden: boolean;
  items: MediaItem[];
  coverItem?: MediaItem;
  previewThumbs: string[];
  latestModified: number;
}

export interface Playlist {
  id: string;
  name: string;
  itemIds: string[];
  createdAt: number;
}

export interface VideoBookmark {
  id: string;
  mediaId: string;
  positionMs: number;
  label: string;
  createdAt: number;
}

export interface EqualizerState {
  enabled: boolean;
  preset: string;
  bands: [number, number, number, number, number];
}

export interface AppSettings {
  theme: ThemeMode;
  startupTab: HomeTab;
  startupSection: TopZoneFilter;
  homeLayout: HomeLayout;
  gridColumns: 2 | 3 | 4 | 5 | 6;
  tilePreviewStyle: TilePreviewStyle;
  showTopZone: boolean;
  defaultSort: SortOption;
  showFilenames: boolean;
  compactGrid: boolean;
  showContinueWatching: boolean;
  showHiddenFolders: boolean;
  reducedMotion: boolean;
  playerNavMode: PlayerNavMode;
  longPressMode: LongPressMode;
  autoPlayNext: boolean;
  continueVideoAudioLocked: boolean;
  lockScreenMediaMode: LockScreenMediaMode;
  orientationPreference: OrientationPreference;
  pauseOnHeadphoneDisconnect: boolean;
  playbackSpeed: number;
  audioPlaybackSpeed: number;
  repeatMode: RepeatMode;
  shuffleEnabled: boolean;
  aspectRatio: AspectRatioMode;
  resumeBehavior: 'resume' | 'restart' | 'ask';
  brightnessGestureEnabled: boolean;
  volumeGestureEnabled: boolean;
  hiddenFolders: string[];
  appLockEnabled: boolean;
  appLockPinHash: string | null;
  appLockPinSalt: string | null;
  pinHash: string | null;
  pinSalt: string | null;
  pinFailedAttempts: number;
  pinLockedUntilMs: number;
  parentGroupOrder: string[];
  horizontalFolderOrder: string[];
  recentSearches: string[];
  equalizer: EqualizerState;
}
