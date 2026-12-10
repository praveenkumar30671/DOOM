import React, { useMemo, useState } from 'react';
import { ArrowLeft, CheckSquare, RotateCcw, Trash2 } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { useWindowedItems } from '../hooks/useWindowedItems';
import { MediaTile } from './MediaTile';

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

export const RecentlyDeletedView: React.FC = () => {
  const {
    items,
    settings,
    openTrashView,
    setOpenTrashView,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
    setSelectedIdsList,
    clearSelection,
    restoreFromTrash,
    deletePermanently,
  } = useEdith();

  const [dragSelectActive, setDragSelectActive] = useState(false);
  const [confirmForeverOpen, setConfirmForeverOpen] = useState(false);

  const trashedItems = useMemo(
    () =>
      items
        .filter((m) => m.isTrashed)
        .sort((a, b) => (b.trashedAtMs || 0) - (a.trashedAtMs || 0)),
    [items]
  );

  const { visibleItems, hasMore, sentinelRef } = useWindowedItems(trashedItems, 100, 120, 'trash');

  if (!openTrashView) return null;

  const gridClass = getGridClass(settings.gridColumns);

  return (
    <div
      className="min-h-screen pb-24 bg-[var(--bg-canvas)]"
      onPointerUp={() => setDragSelectActive(false)}
    >
      <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-3 pt-[env(safe-area-inset-top)] h-14 flex items-center justify-between">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={() => {
              clearSelection();
              setOpenTrashView(false);
            }}
            aria-label="Back to home"
            className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-[var(--text-primary)] hover:bg-[var(--bg-elevated)]"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="min-w-0">
            <h1 className="text-base font-bold text-[var(--text-primary)] truncate">
              Recently Deleted
            </h1>
            <p className="text-[11px] text-[var(--text-muted)] font-mono-num">
              {trashedItems.length} items · Auto-deletes after 30 days
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={() => {
            if (isSelecting) {
              clearSelection();
            } else if (trashedItems[0]) {
              setSelectedIdsList([trashedItems[0].id]);
            }
          }}
          aria-label="Select multiple trashed items"
          className={`min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center ${
            isSelecting
              ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
              : 'text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]'
          }`}
        >
          <CheckSquare className="w-5 h-5" />
        </button>
      </header>

      {isSelecting && (
        <div className="px-4 py-2 bg-[var(--bg-surface)] border-b border-[var(--border-subtle)] flex items-center justify-between">
          <span className="text-xs font-semibold text-[var(--accent-primary)]">
            {selectedIds.length} selected
          </span>
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => setSelectedIdsList(trashedItems.map((m) => m.id))}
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

      {trashedItems.length === 0 ? (
        <div className="py-20 text-center text-sm text-[var(--text-muted)]">
          Recently Deleted is empty.
        </div>
      ) : (
        <>
          <div className={`p-1 grid ${gridClass} gap-0.5`}>
            {visibleItems.map((item) => (
              <MediaTile
                key={item.id}
                item={item}
                sharpCorners
                isSelecting={isSelecting}
                isSelected={selectedIds.includes(item.id)}
                showTrashDays
                showFilename={settings.showFilenames}
                compact={settings.compactGrid}
                onOpen={(it) => openMediaInPlayer(it, trashedItems)}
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
        </>
      )}

      {/* Multi-select Trash Batch Actions */}
      {isSelecting && (
        <div className="fixed bottom-3 left-3 right-3 z-40 p-2.5 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
          <button
            type="button"
            onClick={() => restoreFromTrash(selectedIds)}
            className="px-4 py-2 rounded-xl bg-emerald-600 text-white text-xs font-semibold flex items-center gap-1.5"
          >
            <RotateCcw className="w-4 h-4" />
            <span>Restore ({selectedIds.length})</span>
          </button>
          <button
            type="button"
            onClick={() => setConfirmForeverOpen(true)}
            className="px-4 py-2 rounded-xl bg-rose-600 text-white text-xs font-semibold flex items-center gap-1.5"
          >
            <Trash2 className="w-4 h-4" />
            <span>Delete Forever</span>
          </button>
        </div>
      )}

      {confirmForeverOpen && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-end sm:items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] p-5">
            <h3 className="text-base font-bold text-[var(--text-primary)]">
              Delete Permanently?
            </h3>
            <p className="mt-1.5 text-sm text-[var(--text-secondary)]">
              {selectedIds.length} item{selectedIds.length > 1 ? 's' : ''} will be permanently removed and cannot be recovered.
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmForeverOpen(false)}
                className="px-4 py-2 rounded-xl bg-[var(--bg-elevated)] text-sm font-medium"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={async () => {
                  setConfirmForeverOpen(false);
                  await deletePermanently(selectedIds);
                }}
                className="px-4 py-2 rounded-xl bg-rose-600 text-white text-sm font-semibold"
              >
                Delete Forever
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
