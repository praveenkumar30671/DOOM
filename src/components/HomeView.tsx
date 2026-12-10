import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  ChevronRight,
  Copy,
  Folder,
  FolderInput,
  FolderOpen,
  FolderPlus,
  Heart,
  Lock,
  Plus,
  RefreshCw,
  Search,
  Settings,
  Share2,
  ShieldAlert,
  Sparkles,
  Trash2,
} from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { useWindowedItems } from '../hooks/useWindowedItems';
import { FolderSummary, MediaItem, TopZoneFilter } from '../types/media';
import { CYBERPUNK_BADGE_PALETTE, compareNatural } from '../utils/sorting';
import { useItemThumb } from '../utils/thumbStore';
import { FileManagerView } from './FileManagerView';
import { MediaTile } from './MediaTile';
import { PlaylistsView } from './PlaylistsView';
import { VaultView } from './VaultView';

const TOP_ZONE_ITEMS: { id: TopZoneFilter; label: string }[] = [
  { id: 'all', label: 'All List' },
  { id: 'recent', label: 'Recent Files' },
  { id: 'favorites', label: 'Favourites' },
  { id: 'continue', label: 'Continue Watching' },
  { id: 'playlists', label: 'Playlist' },
  { id: 'protected', label: 'Protected' },
];

function getGridColClass(cols: 2 | 3 | 4 | 5 | 6): string {
  switch (cols) {
    case 2:
      return 'grid-cols-2';
    case 3:
      return 'grid-cols-3';
    case 5:
      return 'grid-cols-5';
    case 6:
      return 'grid-cols-6';
    case 4:
    default:
      return 'grid-cols-4';
  }
}

const FolderPreviewThumb: React.FC<{ item?: MediaItem; alt?: string }> = ({ item, alt = '' }) => {
  const src = useItemThumb(item);
  if (!src) {
    return (
      <div className="w-full h-full bg-[var(--bg-elevated)] flex items-center justify-center text-[var(--text-muted)]">
        <FolderOpen className="w-4 h-4 opacity-50" />
      </div>
    );
  }
  return (
    <img
      src={src}
      alt={alt}
      referrerPolicy="no-referrer"
      decoding="async"
      loading="lazy"
      className="w-full h-full object-cover"
    />
  );
};

const FolderTileCard: React.FC<{
  folder: FolderSummary;
  tilePreviewStyle: 'single' | 'collage2x2';
  moveActive: boolean;
  clipboardMode: 'move' | 'copy' | null;
  onClick: () => void;
}> = React.memo(({ folder, tilePreviewStyle, moveActive, clipboardMode, onClick }) => {
  const { requestThumbForItem } = useEdith();
  const cardRef = useRef<HTMLButtonElement | null>(null);

  const coverSrc = useItemThumb(folder.coverItem);
  const slotItems = useMemo(
    () => folder.items.filter((it) => it.mediaType === 'image' || it.mediaType === 'video').slice(0, 4),
    [folder.items]
  );

  useEffect(() => {
    const count = tilePreviewStyle === 'collage2x2' ? 4 : 1;
    const targets = slotItems.slice(0, count);
    if (targets.length === 0) return;

    const el = cardRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') {
      for (const item of targets) requestThumbForItem(item);
      return;
    }

    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) {
          for (const item of targets) requestThumbForItem(item);
          observer.disconnect();
        }
      },
      { rootMargin: '280px' }
    );
    observer.observe(el);
    return () => observer.disconnect();
  }, [slotItems, tilePreviewStyle, requestThumbForItem]);

  return (
    <button
      ref={cardRef}
      type="button"
      onClick={onClick}
      className="group text-left flex flex-col focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] rounded-2xl"
    >
      <div className="relative w-full aspect-square rounded-2xl overflow-hidden bg-[var(--bg-elevated)] border border-[var(--border-subtle)] transition-transform duration-150 group-active:scale-[0.97]">
        {tilePreviewStyle === 'collage2x2' && slotItems.length >= 2 ? (
          <div className="w-full h-full grid grid-cols-2 grid-rows-2 gap-0.5 bg-[var(--bg-canvas)]">
            {[0, 1, 2, 3].map((slot) => (
              <FolderPreviewThumb key={slot} item={slotItems[slot]} />
            ))}
          </div>
        ) : coverSrc ? (
          <img
            src={coverSrc}
            alt={folder.name}
            referrerPolicy="no-referrer"
            decoding="async"
            loading="lazy"
            className="w-full h-full object-cover"
          />
        ) : (
          <div className="w-full h-full flex items-center justify-center text-[var(--text-muted)]">
            <FolderOpen className="w-7 h-7" />
          </div>
        )}

        {moveActive && (
          <div className="absolute inset-0 bg-blue-600/40 flex items-center justify-center backdrop-blur-[1px]">
            <span className="px-2 py-1 rounded-lg bg-blue-600 text-white text-[11px] font-semibold shadow">
              {clipboardMode === 'copy' ? 'Copy Here' : 'Move Here'}
            </span>
          </div>
        )}
      </div>

      <div className="mt-1.5 px-0.5 flex flex-col">
        <span className="text-xs sm:text-sm font-semibold text-[var(--text-primary)] truncate leading-tight">
          {folder.name}
        </span>
        <span className="text-[11px] text-[var(--text-muted)] font-mono-num leading-tight mt-0.5">
          {folder.items.length} items
        </span>
      </div>
    </button>
  );
});

export const HomeView: React.FC = () => {
  const {
    items,
    settings,
    isLoading,
    isImporting,
    nativeAndroid,
    nativePermission,
    organizedFolders,
    topZoneSection,
    setTopZoneSection,
    setSearchOpen,
    updateSettings,
    setOpenFolderId,
    setOpenTrashView,
    setSettingsOpen,
    requestNativePermissions,
    scanDeviceLibrary,
    importDirectory,
    importFiles,
    seedTestLibrary,
    openMediaInPlayer,
    moveParentGroup,
    reorderHorizontalFolders,
    moveClipboardIds,
    clipboardMode,
    startMoveSelection,
    startCopySelection,
    cancelMoveSelection,
    executeMoveHere,
    toggleFavorite,
    moveToTrash,
    moveToVault,
    shareMediaItems,
    selectedIds,
    isSelecting,
    toggleSelectId,
    clearSelection,
  } = useEdith();

  const [selectedListFolderId, setSelectedListFolderId] = useState<string | null>(null);
  const [draggingBadgeId, setDraggingBadgeId] = useState<string | null>(null);
  const [sliderDragging, setSliderDragging] = useState(false);
  const [fastScrollRatio, setFastScrollRatio] = useState(0);

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const folderInputRef = useRef<HTMLInputElement | null>(null);
  const badgeHoldTimerRef = useRef<number | null>(null);
  const draggingBadgeRef = useRef<string | null>(null);
  const suppressBadgeClickRef = useRef(false);
  const sliderTrackRef = useRef<HTMLDivElement | null>(null);

  const trashedItems = useMemo(() => items.filter((m) => m.isTrashed), [items]);
  const activeItems = useMemo(
    () => items.filter((m) => !m.isTrashed && !m.isVaulted && !settings.hiddenFolders.includes(m.folderId)),
    [items, settings.hiddenFolders]
  );

  const continueWatchingItems = useMemo(
    () =>
      activeItems
        .filter(
          (m) =>
            m.mediaType === 'video' &&
            m.lastPositionMs > 0 &&
            (m.durationMs === 0 || m.lastPositionMs < m.durationMs - 500)
        )
        .sort((a, b) => b.lastPlayedAt - a.lastPlayedAt),
    [activeItems]
  );

  const orderedListFolders = useMemo(() => {
    const base = organizedFolders.allOrderedFolders;
    if (settings.horizontalFolderOrder.length === 0) return base;
    const rank = new Map(settings.horizontalFolderOrder.map((id, idx) => [id, idx]));
    return [...base].sort((a, b) => {
      const ra = rank.get(a.id);
      const rb = rank.get(b.id);
      if (ra !== undefined && rb !== undefined) return ra - rb;
      if (ra !== undefined) return -1;
      if (rb !== undefined) return 1;
      return 0;
    });
  }, [organizedFolders.allOrderedFolders, settings.horizontalFolderOrder]);

  // Fast pool for List mode & Top Zone sections ('recent' | 'favorites' | 'continue')
  const coreFilteredItems = useMemo((): MediaItem[] => {
    if (topZoneSection === 'recent') {
      return [...activeItems].sort((a, b) => b.dateModified - a.dateModified);
    }
    if (topZoneSection === 'favorites') {
      return [...activeItems]
        .filter((m) => m.isFavorite)
        .sort((a, b) => b.dateModified - a.dateModified);
    }
    if (topZoneSection === 'continue') {
      return continueWatchingItems;
    }

    // topZoneSection === 'all' in List mode
    if (selectedListFolderId === '__trash__') {
      return [...trashedItems].sort((a, b) => (b.trashedAtMs || 0) - (a.trashedAtMs || 0));
    }
    if (selectedListFolderId) {
      const found = orderedListFolders.find((f) => f.id === selectedListFolderId);
      if (found) {
        return [...found.items].sort((a, b) => compareNatural(a.name, b.name));
      }
    }
    return [...activeItems].sort((a, b) => compareNatural(a.name, b.name));
  }, [
    topZoneSection,
    activeItems,
    continueWatchingItems,
    selectedListFolderId,
    trashedItems,
    orderedListFolders,
  ]);

  const {
    visibleItems,
    hasMore,
    sentinelRef,
    jumpToIndex,
  } = useWindowedItems(
    coreFilteredItems,
    90,
    120,
    `${settings.homeLayout}:${topZoneSection}:${selectedListFolderId || 'all'}`
  );

  // Clean Pointer-based Touch Hold (~220ms) + Drag Reorder for Folder Badges (works on Android Touch + Mouse)
  const clearBadgeHoldTimer = useCallback(() => {
    if (badgeHoldTimerRef.current) {
      window.clearTimeout(badgeHoldTimerRef.current);
      badgeHoldTimerRef.current = null;
    }
  }, []);

  const swapBadgeIds = useCallback(
    (sourceId: string, targetId: string) => {
      if (sourceId === targetId) return;
      const ids = orderedListFolders.map((f) => f.id);
      const fromIdx = ids.indexOf(sourceId);
      const toIdx = ids.indexOf(targetId);
      if (fromIdx === -1 || toIdx === -1) return;
      const next = [...ids];
      const [moved] = next.splice(fromIdx, 1);
      next.splice(toIdx, 0, moved);
      reorderHorizontalFolders(next);
    },
    [orderedListFolders, reorderHorizontalFolders]
  );

  useEffect(() => {
    const onPointerMove = (ev: PointerEvent) => {
      const activeId = draggingBadgeRef.current;
      if (!activeId) return;
      const el = document.elementFromPoint(ev.clientX, ev.clientY);
      const badgeEl = el?.closest('[data-badge-folder-id]') as HTMLElement | null;
      const targetId = badgeEl?.dataset.badgeFolderId;
      if (targetId && targetId !== activeId) {
        swapBadgeIds(activeId, targetId);
      }
    };
    const onPointerUp = () => {
      clearBadgeHoldTimer();
      if (draggingBadgeRef.current) {
        draggingBadgeRef.current = null;
        setDraggingBadgeId(null);
        window.setTimeout(() => {
          suppressBadgeClickRef.current = false;
        }, 60);
      }
    };
    window.addEventListener('pointermove', onPointerMove);
    window.addEventListener('pointerup', onPointerUp);
    window.addEventListener('pointercancel', onPointerUp);
    return () => {
      window.removeEventListener('pointermove', onPointerMove);
      window.removeEventListener('pointerup', onPointerUp);
      window.removeEventListener('pointercancel', onPointerUp);
    };
  }, [clearBadgeHoldTimer, swapBadgeIds]);

  const handleOpenFolderOrMove = (folder: FolderSummary) => {
    if (moveClipboardIds.length > 0) {
      executeMoveHere(folder.id, folder.name, folder.parentGroup, folder.isSystemFolder);
      return;
    }
    setOpenFolderId(folder.id);
  };

  useEffect(() => {
    const onScroll = () => {
      if (sliderDragging) return;
      const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
      setFastScrollRatio(Math.max(0, Math.min(1, window.scrollY / maxScroll)));
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, [sliderDragging]);

  // Clean Right-Edge Fast Scroll Slider (NO A-Z letters)
  const handleFastSliderPointer = useCallback(
    (clientY: number) => {
      const track = sliderTrackRef.current;
      if (!track || coreFilteredItems.length === 0) return;
      const rect = track.getBoundingClientRect();
      const ratio = Math.max(0, Math.min(1, (clientY - rect.top) / Math.max(1, rect.height)));
      setFastScrollRatio(ratio);
      const targetIdx = Math.min(
        coreFilteredItems.length - 1,
        Math.floor(ratio * coreFilteredItems.length)
      );
      jumpToIndex(targetIdx);
      window.requestAnimationFrame(() => {
        window.requestAnimationFrame(() => {
          const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
          window.scrollTo({ top: ratio * maxScroll, behavior: 'auto' });
        });
      });
    },
    [coreFilteredItems.length, jumpToIndex]
  );

  const totalFolderCount = organizedFolders.allOrderedFolders.length;
  const totalFileCount = activeItems.length;
  const gridColCls = getGridColClass(settings.gridColumns);
  const showTopZone =
    settings.showTopZone &&
    (settings.homeLayout === 'grid' || settings.homeLayout === 'list');

  const showFastListView =
    settings.homeLayout === 'list' ||
    (settings.homeLayout === 'grid' &&
      (topZoneSection === 'recent' || topZoneSection === 'favorites' || topZoneSection === 'continue'));

  return (
    <div className="pb-20">
      <input
        ref={fileInputRef}
        type="file"
        multiple
        accept="image/*,video/*,audio/*,.pdf,.doc,.docx,.txt,.md,.log,.csv,.tsv,.ipynb,.kt,.kts,.java,.ts,.tsx,.js,.jsx,.py,.json,.xml,.html,.css,.sql,.sh,.yaml,.yml,.c,.cpp,.rs,.go,.swift,.dart,.apk,.zip,.rar,.7z,.tar,.gz"
        className="hidden"
        onChange={(e) => {
          if (e.target.files) importFiles(e.target.files);
          e.target.value = '';
        }}
      />
      <input
        ref={folderInputRef}
        type="file"
        multiple
        webkitdirectory=""
        className="hidden"
        onChange={(e) => {
          if (e.target.files) importFiles(e.target.files);
          e.target.value = '';
        }}
      />

      {/* ZONE (i): UPPER TOP ZONE — NO APP LOGO, NO APP NAME */}
      <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] pt-[env(safe-area-inset-top)]">
        <div className="px-3 h-13 flex items-center justify-between gap-2">
          {/* Left: <count> folders / <count> files */}
          <div className="min-w-0 flex flex-col justify-center">
            <span className="text-xs sm:text-[13px] font-bold font-mono-num text-[var(--text-primary)] truncate">
              {totalFolderCount} folders / {totalFileCount} files
            </span>
          </div>

          {/* Center: 3-mode Segmented Toggle (Grid 4-corner dots + List 3 lines + File Manager folder outline) */}
          <div className="flex items-center p-0.5 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] shrink-0">
            <button
              type="button"
              onClick={() => updateSettings({ homeLayout: 'grid' })}
              aria-label="Grid mode"
              title="Grid Mode"
              className={`w-9 h-8 rounded-lg flex items-center justify-center transition-colors ${
                settings.homeLayout === 'grid'
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'text-[var(--text-muted)] hover:text-[var(--text-primary)]'
              }`}
            >
              {/* Four dots at four corners icon */}
              <svg viewBox="0 0 20 20" className="w-4 h-4 fill-current" aria-hidden="true">
                <circle cx="5.5" cy="5.5" r="2.2" />
                <circle cx="14.5" cy="5.5" r="2.2" />
                <circle cx="5.5" cy="14.5" r="2.2" />
                <circle cx="14.5" cy="14.5" r="2.2" />
              </svg>
            </button>

            <button
              type="button"
              onClick={() => updateSettings({ homeLayout: 'list' })}
              aria-label="List mode"
              title="List Mode"
              className={`w-9 h-8 rounded-lg flex items-center justify-center transition-colors ${
                settings.homeLayout === 'list'
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'text-[var(--text-muted)] hover:text-[var(--text-primary)]'
              }`}
            >
              {/* Three stacked horizontal lines icon */}
              <svg viewBox="0 0 20 20" className="w-4 h-4 stroke-current" fill="none" strokeWidth="2.2" strokeLinecap="round" aria-hidden="true">
                <line x1="3.5" y1="5.5" x2="16.5" y2="5.5" />
                <line x1="3.5" y1="10" x2="16.5" y2="10" />
                <line x1="3.5" y1="14.5" x2="16.5" y2="14.5" />
              </svg>
            </button>

            <button
              type="button"
              onClick={() => updateSettings({ homeLayout: 'filemanager' })}
              aria-label="File Manager mode"
              title="File Manager"
              className={`w-9 h-8 rounded-lg flex items-center justify-center transition-colors ${
                settings.homeLayout === 'filemanager'
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'text-[var(--text-muted)] hover:text-[var(--text-primary)]'
              }`}
            >
              <Folder className="w-4 h-4" />
            </button>
          </div>

          {/* Right: Refresh + Search + Settings (far-right corner) */}
          <div className="flex items-center gap-0.5 shrink-0">
            <button
              type="button"
              onClick={() => {
                if (nativeAndroid) {
                  scanDeviceLibrary();
                } else {
                  const win = window as unknown as { showDirectoryPicker?: unknown };
                  if (win.showDirectoryPicker) importDirectory();
                  else folderInputRef.current?.click();
                }
              }}
              disabled={isImporting}
              aria-label="Refresh files"
              title="Refresh storage"
              className="w-9 h-9 rounded-xl flex items-center justify-center text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]"
            >
              <RefreshCw className={`w-4 h-4 ${isImporting ? 'animate-spin' : ''}`} />
            </button>

            <button
              type="button"
              onClick={() => setSearchOpen(true)}
              aria-label="Search files"
              title="Search"
              className="w-9 h-9 rounded-xl flex items-center justify-center text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]"
            >
              <Search className="w-4 h-4" />
            </button>

            <button
              type="button"
              onClick={() => setSettingsOpen(true)}
              aria-label="Open settings"
              title="Settings"
              className="w-9 h-9 rounded-xl flex items-center justify-center text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]"
            >
              <Settings className="w-4.5 h-4.5" />
            </button>
          </div>
        </div>

        {/* ZONE (ii): TOP ZONE — visible ONLY in Grid and List mode */}
        {showTopZone && (
          <div className="px-3 pb-2 pt-0.5 flex items-center gap-1.5 overflow-x-auto no-scrollbar border-t border-[var(--border-subtle)]/50">
            {TOP_ZONE_ITEMS.map((badge) => {
              const active = topZoneSection === badge.id;
              return (
                <button
                  key={badge.id}
                  type="button"
                  onClick={() => {
                    clearSelection();
                    setTopZoneSection(badge.id);
                    if (badge.id !== 'all') setSelectedListFolderId(null);
                  }}
                  className={`min-h-[32px] px-3 rounded-lg text-xs font-semibold whitespace-nowrap shrink-0 transition-colors ${
                    active
                      ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                      : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                  }`}
                >
                  {badge.label}
                </button>
              );
            })}
          </div>
        )}
      </header>

      {/* Native Android Permission Banner when denied or partial */}
      {nativeAndroid && nativePermission && (!nativePermission.granted || nativePermission.partial) && (
        <div className="mx-3 mt-3 p-3.5 rounded-2xl bg-[var(--bg-surface)] border border-amber-500/40 flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 min-w-0">
            <ShieldAlert className="w-5 h-5 text-amber-400 shrink-0" />
            <div className="min-w-0">
              <p className="text-xs font-bold text-[var(--text-primary)]">
                {nativePermission.partial
                  ? 'Partial media permission granted'
                  : 'Storage permission required'}
              </p>
              <p className="text-[11px] text-[var(--text-muted)]">
                Allow storage access to load phone folders, media & documents instantly.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={requestNativePermissions}
            className="px-3 py-1.5 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold shrink-0"
          >
            Allow
          </button>
        </div>
      )}

      {/* Move / Copy Clipboard Banner */}
      {moveClipboardIds.length > 0 && (
        <div className="mx-3 mt-3 p-3 rounded-xl bg-blue-600 text-white flex items-center justify-between gap-3 shadow-md">
          <span className="text-xs sm:text-sm font-medium">
            Tap any folder to {clipboardMode === 'copy' ? 'copy' : 'move'} {moveClipboardIds.length} item
            {moveClipboardIds.length > 1 ? 's' : ''}
          </span>
          <button
            type="button"
            onClick={cancelMoveSelection}
            className="px-3 py-1.5 rounded-lg bg-white/20 text-xs font-semibold hover:bg-white/30 whitespace-nowrap"
          >
            Cancel
          </button>
        </div>
      )}

      {/* ZONE (iii): CORE HOME PAGE */}
      {settings.homeLayout === 'filemanager' ? (
        <FileManagerView />
      ) : topZoneSection === 'protected' ? (
        <VaultView />
      ) : topZoneSection === 'playlists' ? (
        <PlaylistsView />
      ) : !isLoading && items.length === 0 ? (
        /* Fast Empty State without branding/splash card */
        <div className="mx-4 mt-8 p-6 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] text-center max-w-xl lg:mx-auto">
          <p className="text-base font-bold text-[var(--text-primary)]">
            No local files loaded yet
          </p>
          <p className="mt-1.5 text-xs text-[var(--text-secondary)] max-w-md mx-auto">
            {nativeAndroid
              ? 'Grant storage access to index photos, videos, audio, PDFs, notebooks & code files.'
              : 'Open a folder from your device or load sample files to test grid, list & file manager.'}
          </p>
          <div className="mt-5 flex flex-wrap items-center justify-center gap-2.5">
            {nativeAndroid && (
              <button
                type="button"
                disabled={isImporting}
                onClick={requestNativePermissions}
                className="px-4 py-2.5 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold flex items-center gap-2"
              >
                <RefreshCw className="w-4 h-4" />
                <span>Scan Phone Storage</span>
              </button>
            )}
            <button
              type="button"
              disabled={isImporting}
              onClick={() => {
                const win = window as unknown as { showDirectoryPicker?: unknown };
                if (nativeAndroid || win.showDirectoryPicker) {
                  importDirectory();
                } else {
                  folderInputRef.current?.click();
                }
              }}
              className="px-4 py-2.5 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold flex items-center gap-2"
            >
              <FolderPlus className="w-4 h-4" />
              <span>Open Device Folder</span>
            </button>
            <button
              type="button"
              disabled={isImporting}
              onClick={() => fileInputRef.current?.click()}
              className="px-4 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-[var(--text-primary)] border border-[var(--border-subtle)] text-xs font-semibold flex items-center gap-2"
            >
              <Plus className="w-4 h-4" />
              <span>Add Files</span>
            </button>
            <button
              type="button"
              disabled={isImporting}
              onClick={seedTestLibrary}
              className="px-4 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-[var(--text-primary)] border border-[var(--border-subtle)] text-xs font-semibold flex items-center gap-2"
            >
              <Sparkles className="w-4 h-4 text-amber-400" />
              <span>{isImporting ? 'Creating...' : 'Load Sample Library'}</span>
            </button>
          </div>
        </div>
      ) : settings.homeLayout === 'grid' && topZoneSection === 'all' ? (
        /* GRID MODE: Primary Folders -> thin line -> Local Folders (with Up/Down) -> Recently Deleted */
        <div className="px-3 mt-3.5 space-y-5">
          {organizedFolders.systemFolders.length > 0 && (
            <section>
              <h2 className="text-[11px] font-semibold uppercase tracking-wider text-[var(--text-muted)] mb-2.5">
                Primary Folders
              </h2>
              <div className={`grid ${gridColCls} gap-3`}>
                {organizedFolders.systemFolders.map((folder) => (
                  <FolderTileCard
                    key={folder.id}
                    folder={folder}
                    tilePreviewStyle={settings.tilePreviewStyle}
                    moveActive={moveClipboardIds.length > 0}
                    clipboardMode={clipboardMode}
                    onClick={() => handleOpenFolderOrMove(folder)}
                  />
                ))}
              </div>
            </section>
          )}

          {organizedFolders.systemFolders.length > 0 && organizedFolders.localGroups.length > 0 && (
            <hr className="border-[var(--border-subtle)]" />
          )}

          {organizedFolders.localGroups.length > 0 && (
            <section className="space-y-4">
              {organizedFolders.localGroups.map((group, groupIdx) => (
                <div key={group.groupName} className="space-y-4">
                  <div>
                    <div className="flex items-center justify-between mb-2.5 gap-2">
                      <h2 className="text-sm font-semibold text-[var(--text-primary)] truncate">
                        {group.groupName}
                      </h2>
                      <div className="flex items-center gap-1 shrink-0">
                        <button
                          type="button"
                          disabled={groupIdx === 0}
                          onClick={() => moveParentGroup(group.groupName, 'up')}
                          aria-label={`Move ${group.groupName} up`}
                          className="w-8 h-8 rounded-lg flex items-center justify-center bg-[var(--bg-elevated)] text-[var(--text-secondary)] disabled:opacity-30 hover:text-[var(--text-primary)]"
                        >
                          <ArrowUp className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          disabled={groupIdx === organizedFolders.localGroups.length - 1}
                          onClick={() => moveParentGroup(group.groupName, 'down')}
                          aria-label={`Move ${group.groupName} down`}
                          className="w-8 h-8 rounded-lg flex items-center justify-center bg-[var(--bg-elevated)] text-[var(--text-secondary)] disabled:opacity-30 hover:text-[var(--text-primary)]"
                        >
                          <ArrowDown className="w-4 h-4" />
                        </button>
                      </div>
                    </div>

                    <div className={`grid ${gridColCls} gap-3`}>
                      {group.folders.map((folder) => (
                        <FolderTileCard
                          key={folder.id}
                          folder={folder}
                          tilePreviewStyle={settings.tilePreviewStyle}
                          moveActive={moveClipboardIds.length > 0}
                          clipboardMode={clipboardMode}
                          onClick={() => handleOpenFolderOrMove(folder)}
                        />
                      ))}
                    </div>
                  </div>

                  {groupIdx < organizedFolders.localGroups.length - 1 && (
                    <hr className="border-[var(--border-subtle)]" />
                  )}
                </div>
              ))}
            </section>
          )}

          <hr className="border-[var(--border-subtle)]" />

          {/* Recently Deleted at bottom */}
          <section>
            <button
              type="button"
              onClick={() => setOpenTrashView(true)}
              className="w-full flex items-center justify-between p-4 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] hover:bg-[var(--bg-elevated)] transition-colors"
            >
              <div className="flex items-center gap-3.5">
                <div className="w-10 h-10 rounded-xl bg-rose-500/15 text-rose-400 flex items-center justify-center">
                  <Trash2 className="w-5 h-5" />
                </div>
                <div className="text-left">
                  <p className="text-sm font-semibold text-[var(--text-primary)]">
                    Recently Deleted
                  </p>
                  <p className="text-xs text-[var(--text-muted)] font-mono-num">
                    {trashedItems.length} item{trashedItems.length === 1 ? '' : 's'} · 30-day retention
                  </p>
                </div>
              </div>
              <ChevronRight className="w-5 h-5 text-[var(--text-muted)]" />
            </button>
          </section>
        </div>
      ) : (
        /* LIST MODE OR RECENT/FAVORITES/CONTINUE WATCHING VIEW */
        <div className="mt-2.5 relative">
          {/* Cyberpunk Folder Badges (only in List Mode -> All List) */}
          {settings.homeLayout === 'list' && topZoneSection === 'all' && (
            <div className="px-3 pb-2">
              <div className="flex items-center gap-2 overflow-x-auto no-scrollbar py-1">
                {orderedListFolders.map((folder, idx) => {
                  const color = CYBERPUNK_BADGE_PALETTE[idx % CYBERPUNK_BADGE_PALETTE.length];
                  const isSelected = selectedListFolderId === folder.id;
                  const isDragging = draggingBadgeId === folder.id;
                  return (
                    <button
                      key={folder.id}
                      type="button"
                      data-badge-folder-id={folder.id}
                      onPointerDown={(e) => {
                        clearBadgeHoldTimer();
                        suppressBadgeClickRef.current = false;
                        const pointerTarget = e.currentTarget;
                        const pointerId = e.pointerId;
                        badgeHoldTimerRef.current = window.setTimeout(() => {
                          draggingBadgeRef.current = folder.id;
                          setDraggingBadgeId(folder.id);
                          suppressBadgeClickRef.current = true;
                          try {
                            pointerTarget.releasePointerCapture(pointerId);
                          } catch {
                            // ignore
                          }
                        }, 220);
                      }}
                      onClick={() => {
                        if (suppressBadgeClickRef.current) return;
                        setSelectedListFolderId(isSelected ? null : folder.id);
                      }}
                      style={{
                        backgroundColor: color.bg,
                        color: color.text,
                        borderColor: color.border,
                        touchAction: isDragging ? 'none' : 'pan-x',
                      }}
                      className={`min-h-[36px] px-3 rounded-xl border text-xs font-bold whitespace-nowrap shrink-0 flex items-center gap-1.5 shadow-sm transition-transform select-none ${
                        isDragging
                          ? 'scale-105 ring-2 ring-white z-20 opacity-95'
                          : isSelected
                          ? 'ring-2 ring-white scale-[1.03]'
                          : 'opacity-90 hover:opacity-100'
                      }`}
                      title="Hold and drag to reorder"
                    >
                      <span>{folder.name}</span>
                      <span className="opacity-80 font-mono-num">({folder.items.length})</span>
                    </button>
                  );
                })}

                {/* Black Recently Deleted badge at the end */}
                <button
                  type="button"
                  onClick={() =>
                    setSelectedListFolderId(
                      selectedListFolderId === '__trash__' ? null : '__trash__'
                    )
                  }
                  className={`min-h-[36px] px-3 rounded-xl border text-xs font-bold whitespace-nowrap shrink-0 flex items-center gap-1.5 bg-black text-white border-zinc-700 ${
                    selectedListFolderId === '__trash__' ? 'ring-2 ring-rose-400 scale-[1.03]' : ''
                  }`}
                >
                  <Trash2 className="w-3.5 h-3.5 text-rose-400" />
                  <span>Recently Deleted ({trashedItems.length})</span>
                </button>
              </div>
            </div>
          )}

          {/* Selection Header if selecting */}
          {isSelecting && (
            <div className="mx-3 mb-2 px-3 py-2 rounded-xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex items-center justify-between">
              <span className="text-xs font-semibold text-[var(--accent-primary)]">
                {selectedIds.length} selected
              </span>
              <button
                type="button"
                onClick={clearSelection}
                className="text-xs font-medium text-[var(--text-muted)] underline"
              >
                Clear
              </button>
            </div>
          )}

          {/* File Pool */}
          {coreFilteredItems.length === 0 ? (
            <div className="py-16 text-center text-sm text-[var(--text-muted)]">
              No files found in this section.
            </div>
          ) : showFastListView && settings.homeLayout === 'grid' ? (
            /* Grid mode inside Recent / Favorites / Continue Watching -> sharp 2-6 col grid */
            <div className={`px-2 grid ${gridColCls} gap-0.5`}>
              {visibleItems.map((item) => (
                <MediaTile
                  key={item.id}
                  item={item}
                  variant="tile"
                  sharpCorners
                  isSelecting={isSelecting}
                  isSelected={selectedIds.includes(item.id)}
                  showFilename={settings.showFilenames}
                  onOpen={(it) => openMediaInPlayer(it, coreFilteredItems)}
                  onToggleSelect={toggleSelectId}
                  onStartDragSelect={(id) => toggleSelectId(id)}
                />
              ))}
            </div>
          ) : (
            /* List mode -> fast windowed vertical rows */
            <div className="px-3 pr-6 space-y-1.5">
              {visibleItems.map((item) => (
                <MediaTile
                  key={item.id}
                  item={item}
                  variant="list"
                  isSelecting={isSelecting}
                  isSelected={selectedIds.includes(item.id)}
                  onOpen={(it) => openMediaInPlayer(it, coreFilteredItems)}
                  onToggleSelect={toggleSelectId}
                  onStartDragSelect={(id) => toggleSelectId(id)}
                  showTrashDays={selectedListFolderId === '__trash__'}
                  compact={settings.compactGrid}
                />
              ))}
            </div>
          )}

          {hasMore && <div ref={sentinelRef} className="h-14" />}

          {/* Clean Right-Edge Draggable Fast-Scroll Slider (NO A-Z letters) */}
          {coreFilteredItems.length > 35 && (
            <div
              ref={sliderTrackRef}
              onPointerDown={(e) => {
                e.currentTarget.setPointerCapture(e.pointerId);
                setSliderDragging(true);
                handleFastSliderPointer(e.clientY);
              }}
              onPointerMove={(e) => {
                if (!sliderDragging) return;
                handleFastSliderPointer(e.clientY);
              }}
              onPointerUp={() => setSliderDragging(false)}
              onPointerCancel={() => setSliderDragging(false)}
              className="fixed right-0.5 top-28 bottom-20 w-5 z-20 flex items-center justify-center touch-none cursor-ns-resize"
              aria-label="Fast scroll slider"
            >
              <div className="w-1 h-full rounded-full bg-[var(--border-subtle)]/45 relative flex items-center justify-center">
                <div
                  style={{
                    top: `${Math.min(90, Math.round(fastScrollRatio * 90))}%`,
                  }}
                  className={`absolute w-2.5 h-10 -translate-x-0 rounded-full transition-colors ${
                    sliderDragging ? 'bg-sky-400 shadow-[0_0_8px_#38bdf8]' : 'bg-sky-500/75'
                  }`}
                />
              </div>
            </div>
          )}
        </div>
      )}

      {/* Multi-select Action Bar on Home List / Top Zone */}
      {isSelecting && (
        <div className="fixed bottom-3 left-3 right-3 z-40 p-2 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
          <button
            type="button"
            onClick={() =>
              shareMediaItems(
                coreFilteredItems.filter((m) => selectedIds.includes(m.id)),
                'Doom Media'
              )
            }
            className="flex flex-col items-center gap-0.5 px-2 py-1"
          >
            <Share2 className="w-4 h-4" />
            <span className="text-[10px]">Share</span>
          </button>
          <button
            type="button"
            onClick={() => toggleFavorite(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-2 py-1"
          >
            <Heart className="w-4 h-4" />
            <span className="text-[10px]">Favourite</span>
          </button>
          <button
            type="button"
            onClick={() => startMoveSelection(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-2 py-1"
          >
            <FolderInput className="w-4 h-4" />
            <span className="text-[10px]">Move</span>
          </button>
          <button
            type="button"
            onClick={() => startCopySelection(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-2 py-1"
          >
            <Copy className="w-4 h-4" />
            <span className="text-[10px]">Copy</span>
          </button>
          <button
            type="button"
            onClick={() => moveToVault(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-2 py-1"
          >
            <Lock className="w-4 h-4" />
            <span className="text-[10px]">Protected</span>
          </button>
          <button
            type="button"
            onClick={() => moveToTrash(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-2 py-1 text-rose-400"
          >
            <Trash2 className="w-4 h-4" />
            <span className="text-[10px]">Delete</span>
          </button>
        </div>
      )}
    </div>
  );
};
