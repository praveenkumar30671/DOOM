import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  ArrowUpDown,
  CheckSquare,
  Copy,
  EyeOff,
  FolderInput,
  Heart,
  ListPlus,
  Lock,
  Share2,
  Trash2,
  X,
} from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { useWindowedItems } from '../hooks/useWindowedItems';
import { SortOption } from '../types/media';
import { sortMediaItems } from '../utils/sorting';
import { MediaTile } from './MediaTile';

const SORT_LABELS: { id: SortOption; label: string }[] = [
  { id: 'nameAsc', label: 'Name (1–9 / A–Z)' },
  { id: 'dateModifiedDesc', label: 'Modified (Newest)' },
  { id: 'dateModifiedAsc', label: 'Modified (Oldest)' },
  { id: 'dateAddedDesc', label: 'Added (Newest)' },
  { id: 'nameDesc', label: 'Name (Z–A)' },
  { id: 'sizeDesc', label: 'Largest First' },
  { id: 'sizeAsc', label: 'Smallest First' },
  { id: 'durationDesc', label: 'Longest Duration' },
];

function getGridClass(cols: 2 | 3 | 4 | 5 | 6): string {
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

export const FolderDetailView: React.FC = () => {
  const {
    items,
    playlists,
    settings,
    openFolderId,
    setOpenFolderId,
    updateSettings,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
    setSelectedIdsList,
    clearSelection,
    moveClipboardIds,
    clipboardMode,
    executeMoveHere,
    startMoveSelection,
    startCopySelection,
    moveToTrash,
    toggleFavorite,
    moveToVault,
    addItemsToPlaylist,
    createPlaylist,
    toggleFolderHidden,
    shareMediaItems,
    showToast,
  } = useEdith();

  const [sortBy, setSortBy] = useState<SortOption>(settings.defaultSort);
  const [dragSelectActive, setDragSelectActive] = useState(false);
  const [confirmDeleteOpen, setConfirmDeleteOpen] = useState(false);
  const [playlistModalOpen, setPlaylistModalOpen] = useState(false);
  const [newPlaylistName, setNewPlaylistName] = useState('');
  const [sliderDragging, setSliderDragging] = useState(false);
  const [fastScrollRatio, setFastScrollRatio] = useState(0);
  const pinchDistRef = useRef<number | null>(null);
  const sliderTrackRef = useRef<HTMLDivElement | null>(null);

  const folderItems = useMemo(() => {
    if (!openFolderId) return [];
    const filtered = items.filter(
      (m) => m.folderId === openFolderId && !m.isTrashed && !m.isVaulted
    );
    return sortMediaItems(filtered, sortBy);
  }, [items, openFolderId, sortBy]);

  const { visibleItems, hasMore, sentinelRef, jumpToIndex } = useWindowedItems(
    folderItems,
    100,
    120,
    `${openFolderId || 'none'}:${sortBy}`
  );

  useEffect(() => {
    if (openFolderId) {
      setFastScrollRatio(0);
      window.scrollTo({ top: 0, behavior: 'auto' });
    }
  }, [openFolderId]);

  useEffect(() => {
    const onScroll = () => {
      if (sliderDragging) return;
      const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
      setFastScrollRatio(Math.max(0, Math.min(1, window.scrollY / maxScroll)));
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, [sliderDragging]);

  const handleFastSliderPointer = useCallback(
    (clientY: number) => {
      const track = sliderTrackRef.current;
      if (!track || folderItems.length === 0) return;
      const rect = track.getBoundingClientRect();
      const ratio = Math.max(0, Math.min(1, (clientY - rect.top) / Math.max(1, rect.height)));
      setFastScrollRatio(ratio);
      const targetIdx = Math.min(
        folderItems.length - 1,
        Math.floor(ratio * folderItems.length)
      );
      jumpToIndex(targetIdx);
      window.requestAnimationFrame(() => {
        window.requestAnimationFrame(() => {
          const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
          window.scrollTo({ top: ratio * maxScroll, behavior: 'auto' });
        });
      });
    },
    [folderItems.length, jumpToIndex]
  );

  const folderMeta = folderItems[0];
  const folderName = folderMeta?.folderName || 'Folder';
  const parentGroup = folderMeta?.parentGroup || 'Local Folders';
  const isSystem = folderMeta?.isSystemFolder || false;

  if (!openFolderId) return null;

  const gridClass = getGridClass(settings.gridColumns);

  const handleTouchStart = (e: React.TouchEvent) => {
    if (e.touches.length === 2) {
      const dx = e.touches[0].clientX - e.touches[1].clientX;
      const dy = e.touches[0].clientY - e.touches[1].clientY;
      pinchDistRef.current = Math.hypot(dx, dy);
    }
  };

  const handleTouchMove = (e: React.TouchEvent) => {
    if (e.touches.length === 2 && pinchDistRef.current !== null) {
      const dx = e.touches[0].clientX - e.touches[1].clientX;
      const dy = e.touches[0].clientY - e.touches[1].clientY;
      const dist = Math.hypot(dx, dy);
      const diff = dist - pinchDistRef.current;
      if (diff > 45 && settings.gridColumns > 2) {
        updateSettings({ gridColumns: (settings.gridColumns - 1) as 2 | 3 | 4 | 5 | 6 });
        pinchDistRef.current = dist;
      } else if (diff < -45 && settings.gridColumns < 6) {
        updateSettings({ gridColumns: (settings.gridColumns + 1) as 2 | 3 | 4 | 5 | 6 });
        pinchDistRef.current = dist;
      }
    }
  };

  const handleShareSelected = async () => {
    const selectedItems = folderItems.filter((m) => selectedIds.includes(m.id));
    await shareMediaItems(selectedItems, folderName);
  };

  return (
    <div
      className="min-h-screen pb-24 bg-[var(--bg-canvas)] relative"
      onPointerUp={() => setDragSelectActive(false)}
      onTouchStart={handleTouchStart}
      onTouchMove={handleTouchMove}
    >
      {/* Top Bar */}
      <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-3 pt-[calc(env(safe-area-inset-top)+0.5rem)] pb-2 space-y-2">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            <button
              type="button"
              onClick={() => {
                clearSelection();
                setOpenFolderId(null);
              }}
              aria-label="Back to home"
              className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-[var(--text-primary)] hover:bg-[var(--bg-elevated)]"
            >
              <ArrowLeft className="w-5 h-5" />
            </button>
            <div className="min-w-0">
              <h1 className="text-base font-bold text-[var(--text-primary)] truncate">
                {folderName}
              </h1>
              <p className="text-[11px] text-[var(--text-muted)] font-mono-num">
                {folderItems.length} files · {parentGroup}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1 shrink-0">
            <div className="flex items-center p-0.5 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)]">
              {([2, 3, 4, 5, 6] as const).map((cols) => (
                <button
                  key={cols}
                  type="button"
                  onClick={() => updateSettings({ gridColumns: cols })}
                  className={`px-1.5 py-1 text-[11px] font-mono-num font-semibold rounded-md ${
                    settings.gridColumns === cols
                      ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                      : 'text-[var(--text-muted)]'
                  }`}
                >
                  {cols}
                </button>
              ))}
            </div>

            <button
              type="button"
              onClick={() => {
                if (isSelecting) {
                  clearSelection();
                } else if (folderItems[0]) {
                  setSelectedIdsList([folderItems[0].id]);
                }
              }}
              aria-label="Toggle multi-select"
              className={`min-w-[36px] min-h-[36px] rounded-xl flex items-center justify-center ${
                isSelecting
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]'
              }`}
              title="Select multiple files"
            >
              <CheckSquare className="w-4.5 h-4.5" />
            </button>

            <button
              type="button"
              onClick={() => {
                toggleFolderHidden(openFolderId);
                setOpenFolderId(null);
                showToast('Folder hidden');
              }}
              aria-label="Hide folder"
              className="min-w-[36px] min-h-[36px] rounded-xl flex items-center justify-center text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]"
              title="Hide folder"
            >
              <EyeOff className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Sort Selector Bar */}
        <div className="flex items-center gap-2 overflow-x-auto no-scrollbar pb-0.5">
          <ArrowUpDown className="w-3.5 h-3.5 text-[var(--text-muted)] shrink-0" />
          <select
            value={sortBy}
            onChange={(e) => setSortBy(e.target.value as SortOption)}
            aria-label="Sort folder files"
            className="text-xs font-medium bg-[var(--bg-elevated)] text-[var(--text-primary)] border border-[var(--border-subtle)] rounded-lg px-2.5 py-1.5 focus:outline-none"
          >
            {SORT_LABELS.map((opt) => (
              <option key={opt.id} value={opt.id}>
                {opt.label}
              </option>
            ))}
          </select>
        </div>
      </header>

      {/* Move / Copy Here Bar */}
      {moveClipboardIds.length > 0 && (
        <div className="mx-3 mt-3 p-3 rounded-xl bg-blue-600 text-white flex items-center justify-between">
          <span className="text-sm font-medium">
            {clipboardMode === 'copy' ? 'Copy' : 'Move'} {moveClipboardIds.length} item
            {moveClipboardIds.length > 1 ? 's' : ''} here
          </span>
          <button
            type="button"
            onClick={() => executeMoveHere(openFolderId, folderName, parentGroup, isSystem)}
            className="px-3.5 py-1.5 rounded-lg bg-white text-blue-700 text-xs font-bold"
          >
            {clipboardMode === 'copy' ? 'Copy Here' : 'Move Here'}
          </button>
        </div>
      )}

      {/* Multi-Select Subbar */}
      {isSelecting && (
        <div className="px-4 py-2 bg-[var(--bg-surface)] border-b border-[var(--border-subtle)] flex items-center justify-between">
          <span className="text-xs font-semibold text-[var(--accent-primary)]">
            {selectedIds.length} selected
          </span>
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => setSelectedIdsList(folderItems.map((m) => m.id))}
              className="text-xs font-medium text-[var(--text-primary)]"
            >
              Select All
            </button>
            <button
              type="button"
              onClick={clearSelection}
              className="text-xs font-medium text-[var(--text-muted)]"
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      {/* Tight Sharp-Corner Gallery Grid (2-6 columns, windowed for N-file speed) */}
      <div className={`p-1 ${folderItems.length > 35 ? 'pr-4' : ''} grid ${gridClass} gap-0.5`}>
        {visibleItems.map((item) => (
          <MediaTile
            key={item.id}
            item={item}
            sharpCorners
            isSelecting={isSelecting}
            isSelected={selectedIds.includes(item.id)}
            showFilename={settings.showFilenames}
            compact={settings.compactGrid}
            onOpen={(it) => openMediaInPlayer(it, folderItems)}
            onToggleSelect={toggleSelectId}
            onStartDragSelect={(id) => {
              setDragSelectActive(true);
              if (!selectedIds.includes(id)) toggleSelectId(id);
            }}
            onDragEnterSelect={(id) => {
              if (dragSelectActive && !selectedIds.includes(id)) {
                toggleSelectId(id);
              }
            }}
          />
        ))}
      </div>

      {hasMore && <div ref={sentinelRef} className="h-14" />}

      {/* Right-Edge Fast Scroll Slider inside Large Folders */}
      {folderItems.length > 35 && (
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
              className={`absolute w-2.5 h-10 rounded-full transition-colors ${
                sliderDragging ? 'bg-sky-400 shadow-[0_0_8px_#38bdf8]' : 'bg-sky-500/75'
              }`}
            />
          </div>
        </div>
      )}

      {folderItems.length === 0 && (
        <div className="py-16 text-center text-sm text-[var(--text-muted)]">
          This folder is empty.
        </div>
      )}

      {/* Multi-Select Action Bar */}
      {isSelecting && (
        <div className="fixed bottom-3 left-3 right-3 z-40 p-2 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
          <button
            type="button"
            onClick={handleShareSelected}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-[var(--text-primary)]"
          >
            <Share2 className="w-4 h-4" />
            <span className="text-[10px]">Share</span>
          </button>
          <button
            type="button"
            onClick={() => toggleFavorite(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-[var(--text-primary)]"
          >
            <Heart className="w-4 h-4" />
            <span className="text-[10px]">Fav</span>
          </button>
          <button
            type="button"
            onClick={() => startMoveSelection(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-[var(--text-primary)]"
          >
            <FolderInput className="w-4 h-4" />
            <span className="text-[10px]">Move</span>
          </button>
          <button
            type="button"
            onClick={() => startCopySelection(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-[var(--text-primary)]"
          >
            <Copy className="w-4 h-4" />
            <span className="text-[10px]">Copy</span>
          </button>
          <button
            type="button"
            onClick={() => setPlaylistModalOpen(true)}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-[var(--text-primary)]"
          >
            <ListPlus className="w-4 h-4" />
            <span className="text-[10px]">List</span>
          </button>
          <button
            type="button"
            onClick={() => moveToVault(selectedIds)}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-[var(--text-primary)]"
          >
            <Lock className="w-4 h-4" />
            <span className="text-[10px]">Safe</span>
          </button>
          <button
            type="button"
            onClick={() => setConfirmDeleteOpen(true)}
            className="flex flex-col items-center gap-0.5 px-1.5 py-1 text-rose-400"
          >
            <Trash2 className="w-4 h-4" />
            <span className="text-[10px]">Delete</span>
          </button>
        </div>
      )}

      {/* Single-step Delete Confirmation */}
      {confirmDeleteOpen && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-end sm:items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] p-5">
            <h3 className="text-base font-bold text-[var(--text-primary)]">
              Move to Recently Deleted?
            </h3>
            <p className="mt-1.5 text-sm text-[var(--text-secondary)]">
              {selectedIds.length} item{selectedIds.length > 1 ? 's' : ''} will stay in Recently Deleted for 30 days.
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmDeleteOpen(false)}
                className="px-4 py-2 rounded-xl bg-[var(--bg-elevated)] text-sm font-medium text-[var(--text-primary)]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={async () => {
                  setConfirmDeleteOpen(false);
                  await moveToTrash(selectedIds);
                }}
                className="px-4 py-2 rounded-xl bg-rose-600 text-white text-sm font-semibold"
              >
                Move to Trash
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Add to Playlist Sheet */}
      {playlistModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-end sm:items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] p-5">
            <div className="flex items-center justify-between mb-3">
              <h3 className="text-base font-bold text-[var(--text-primary)]">Add to Playlist</h3>
              <button
                type="button"
                onClick={() => setPlaylistModalOpen(false)}
                className="p-1 text-[var(--text-muted)]"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <div className="space-y-2 max-h-48 overflow-y-auto">
              {playlists.map((pl) => (
                <button
                  key={pl.id}
                  type="button"
                  onClick={async () => {
                    await addItemsToPlaylist(pl.id, selectedIds);
                    setPlaylistModalOpen(false);
                    clearSelection();
                  }}
                  className="w-full px-3 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-left text-sm font-medium text-[var(--text-primary)] flex justify-between"
                >
                  <span>{pl.name}</span>
                  <span className="text-xs text-[var(--text-muted)] font-mono-num">
                    {pl.itemIds.length}
                  </span>
                </button>
              ))}
            </div>

            <div className="mt-4 flex gap-2">
              <input
                type="text"
                value={newPlaylistName}
                onChange={(e) => setNewPlaylistName(e.target.value)}
                placeholder="New playlist name"
                className="flex-1 px-3 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-sm text-[var(--text-primary)]"
              />
              <button
                type="button"
                onClick={async () => {
                  if (!newPlaylistName.trim()) return;
                  await createPlaylist(newPlaylistName, selectedIds);
                  setNewPlaylistName('');
                  setPlaylistModalOpen(false);
                  clearSelection();
                }}
                className="px-3.5 py-2 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-sm font-semibold"
              >
                Create
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
