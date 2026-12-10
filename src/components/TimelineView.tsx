import React, { useMemo, useRef, useState } from 'react';
import { CheckSquare, Trash2 } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { MediaItem, TimelineTypeFilter } from '../types/media';
import { MediaTile } from './MediaTile';

function getDateGroupLabel(ts: number): string {
  const now = new Date();
  const date = new Date(ts);
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startOfYesterday = startOfToday - 24 * 60 * 60 * 1000;
  const startOfWeek = startOfToday - 6 * 24 * 60 * 60 * 1000;

  if (ts >= startOfToday) return 'Today';
  if (ts >= startOfYesterday) return 'Yesterday';
  if (ts >= startOfWeek) return 'This Week';
  return date.toLocaleDateString(undefined, { month: 'long', year: 'numeric' });
}

export const TimelineView: React.FC = () => {
  const {
    items,
    settings,
    updateSettings,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
    setSelectedIdsList,
    clearSelection,
    moveToTrash,
  } = useEdith();

  const [typeFilter, setTypeFilter] = useState<TimelineTypeFilter>('all');
  const [scrubberBubble, setScrubberBubble] = useState<string | null>(null);
  const sectionRefs = useRef<Record<string, HTMLElement | null>>({});

  const activeItems = useMemo(
    () =>
      items
        .filter(
          (m) =>
            !m.isTrashed &&
            !m.isVaulted &&
            !settings.hiddenFolders.includes(m.folderId) &&
            (typeFilter === 'all' ? m.mediaType !== 'document' && m.mediaType !== 'code' : m.mediaType === typeFilter)
        )
        .sort((a, b) => b.dateModified - a.dateModified),
    [items, settings.hiddenFolders, typeFilter]
  );

  const grouped = useMemo(() => {
    const map = new Map<string, MediaItem[]>();
    for (const item of activeItems) {
      const label = getDateGroupLabel(item.dateModified);
      const arr = map.get(label) || [];
      arr.push(item);
      map.set(label, arr);
    }
    return Array.from(map.entries());
  }, [activeItems]);

  const gridClass =
    settings.gridColumns === 2
      ? 'grid-cols-2'
      : settings.gridColumns === 4
      ? 'grid-cols-4'
      : 'grid-cols-3';

  const handleScrub = (e: React.ChangeEvent<HTMLInputElement>) => {
    const idx = Number(e.target.value);
    const group = grouped[idx];
    if (!group) return;
    setScrubberBubble(group[0]);
    sectionRefs.current[group[0]]?.scrollIntoView({ behavior: 'auto', block: 'start' });
  };

  return (
    <div className="pb-28 relative">
      <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/90 backdrop-blur-md border-b border-[var(--border-subtle)] px-4 py-2.5 space-y-2">
        <div className="flex items-center justify-between">
          <h1 className="font-display text-lg font-bold text-[var(--text-primary)]">
            Photos & Videos
          </h1>
          <div className="flex items-center gap-1.5">
            <div className="flex items-center p-0.5 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)]">
              {([2, 3, 4] as const).map((cols) => (
                <button
                  key={cols}
                  type="button"
                  onClick={() => updateSettings({ gridColumns: cols })}
                  className={`px-2 py-1 text-[11px] font-mono-num font-semibold rounded-md ${
                    settings.gridColumns === cols
                      ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                      : 'text-[var(--text-muted)]'
                  }`}
                >
                  {cols}×
                </button>
              ))}
            </div>
            <button
              type="button"
              onClick={() => {
                if (isSelecting) clearSelection();
                else if (activeItems[0]) setSelectedIdsList([activeItems[0].id]);
              }}
              aria-label="Toggle multi-select"
              className={`min-w-[36px] min-h-[36px] rounded-lg flex items-center justify-center ${
                isSelecting
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]'
              }`}
            >
              <CheckSquare className="w-4 h-4" />
            </button>
          </div>
        </div>

        <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
          {(
            [
              ['all', 'All Media'],
              ['image', 'Photos'],
              ['video', 'Videos'],
              ['audio', 'Audio'],
            ] as const
          ).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setTypeFilter(id)}
              className={`px-3 py-1 rounded-lg text-xs font-semibold whitespace-nowrap ${
                typeFilter === id
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
              }`}
            >
              {label}
            </button>
          ))}
        </div>
      </header>

      {grouped.length === 0 ? (
        <div className="py-16 text-center text-sm text-[var(--text-muted)]">
          No media files in this filter yet.
        </div>
      ) : (
        <div className="px-3 space-y-5 mt-3 pr-7">
          {grouped.map(([label, groupItems]) => (
            <section
              key={label}
              ref={(el) => {
                sectionRefs.current[label] = el;
              }}
            >
              <div className="sticky top-[88px] z-20 py-1.5 bg-[var(--bg-canvas)]/95 backdrop-blur-sm flex items-center justify-between">
                <h2 className="text-sm font-bold text-[var(--text-primary)]">{label}</h2>
                <span className="text-xs text-[var(--text-muted)] font-mono-num">
                  {groupItems.length}
                </span>
              </div>
              <div className={`grid ${gridClass} ${settings.compactGrid ? 'gap-1' : 'gap-2'} mt-1`}>
                {groupItems.map((item) => (
                  <MediaTile
                    key={item.id}
                    item={item}
                    isSelecting={isSelecting}
                    isSelected={selectedIds.includes(item.id)}
                    showFilename={settings.showFilenames}
                    compact={settings.compactGrid}
                    onOpen={(it) => openMediaInPlayer(it, activeItems)}
                    onToggleSelect={toggleSelectId}
                  />
                ))}
              </div>
            </section>
          ))}
        </div>
      )}

      {isSelecting && (
        <div className="fixed bottom-16 left-0 right-0 z-40 mx-3 p-2.5 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-between px-4">
          <span className="text-xs font-semibold text-[var(--accent-primary)]">
            {selectedIds.length} selected
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={clearSelection}
              className="px-3 py-1.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-medium"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={() => moveToTrash(selectedIds)}
              className="px-3 py-1.5 rounded-xl bg-rose-600 text-white text-xs font-semibold flex items-center gap-1"
            >
              <Trash2 className="w-3.5 h-3.5" />
              <span>Trash</span>
            </button>
          </div>
        </div>
      )}

      {/* Fast-Scroll Date Scrubber */}
      {grouped.length > 1 && (
        <div className="fixed right-1 top-32 bottom-24 z-30 flex items-center">
          {scrubberBubble && (
            <div className="mr-3 px-3 py-1.5 rounded-xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] shadow-lg text-xs font-semibold text-[var(--text-primary)] whitespace-nowrap">
              {scrubberBubble}
            </div>
          )}
          <input
            type="range"
            min={0}
            max={grouped.length - 1}
            defaultValue={0}
            onChange={handleScrub}
            onPointerUp={() => setTimeout(() => setScrubberBubble(null), 900)}
            onTouchEnd={() => setTimeout(() => setScrubberBubble(null), 900)}
            aria-label="Fast scroll by date"
            className="w-28 -rotate-90 origin-center accent-[var(--accent-primary)] cursor-pointer opacity-70 hover:opacity-100"
          />
        </div>
      )}
    </div>
  );
};
