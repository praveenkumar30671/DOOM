import React, { useMemo, useState } from 'react';
import { ArrowLeft, Clock, Copy, FolderInput, Heart, Lock, Search, Share2, Trash2, X } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { useWindowedItems } from '../hooks/useWindowedItems';
import { MediaTile } from './MediaTile';

type SearchFilter = 'all' | 'image' | 'video' | 'audio' | 'document' | 'code' | 'apk' | 'archive' | 'favorites';

export const SearchView: React.FC = () => {
  const {
    items,
    settings,
    setSearchOpen,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
    clearSelection,
    startMoveSelection,
    startCopySelection,
    toggleFavorite,
    moveToVault,
    moveToTrash,
    shareMediaItems,
    addRecentSearch,
    clearRecentSearches,
  } = useEdith();

  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<SearchFilter>('all');

  const results = useMemo(() => {
    const q = query.trim().toLowerCase();
    return items
      .filter((m) => !m.isTrashed && !m.isVaulted && !settings.hiddenFolders.includes(m.folderId))
      .filter((m) => {
        if (filter === 'favorites') return m.isFavorite;
        if (filter !== 'all') return m.mediaType === filter;
        return true;
      })
      .filter((m) => {
        if (!q) return true;
        return (
          m.name.toLowerCase().includes(q) ||
          m.folderName.toLowerCase().includes(q) ||
          m.relativePath.toLowerCase().includes(q) ||
          m.mimeType.toLowerCase().includes(q) ||
          (m.artist || '').toLowerCase().includes(q) ||
          (m.album || '').toLowerCase().includes(q)
        );
      })
      .sort((a, b) => b.dateModified - a.dateModified);
  }, [items, settings.hiddenFolders, query, filter]);

  const { visibleItems, hasMore, sentinelRef } = useWindowedItems(
    results,
    80,
    100,
    `${filter}:${query}`
  );

  return (
    <div className="pb-24">
      <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] p-3 pt-[calc(env(safe-area-inset-top)+0.5rem)] space-y-2.5">
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => {
              clearSelection();
              setSearchOpen(false);
            }}
            aria-label="Back to home"
            className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center bg-[var(--bg-elevated)] text-[var(--text-primary)] shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (query.trim()) addRecentSearch(query);
            }}
            className="relative flex-1 flex items-center"
          >
            <Search className="w-4 h-4 text-[var(--text-muted)] absolute left-3.5" />
            <input
              type="text"
              autoFocus
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search files, folders, docs, code..."
              className="w-full pl-10 pr-10 py-2.5 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-sm text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus:outline-none focus:ring-2 focus:ring-[var(--accent-primary)]"
            />
            {query && (
              <button
                type="button"
                onClick={() => setQuery('')}
                aria-label="Clear search"
                className="absolute right-2.5 p-1 text-[var(--text-muted)]"
              >
                <X className="w-4 h-4" />
              </button>
            )}
          </form>
        </div>

        <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
          {(
            [
              ['all', 'All'],
              ['video', 'Videos'],
              ['image', 'Photos'],
              ['audio', 'Audio'],
              ['document', 'Docs'],
              ['code', 'Code'],
              ['apk', 'APKs'],
              ['archive', 'Archives'],
              ['favorites', 'Favourites'],
            ] as const
          ).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setFilter(id)}
              className={`px-3 py-1.5 rounded-lg text-xs font-semibold whitespace-nowrap ${
                filter === id
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
              }`}
            >
              {label}
            </button>
          ))}
        </div>
      </header>

      <div className="px-3 pt-3 space-y-3">
        {!query && settings.recentSearches.length > 0 && (
          <div>
            <div className="flex items-center justify-between mb-1.5">
              <span className="text-xs font-semibold text-[var(--text-muted)]">Recent Searches</span>
              <button
                type="button"
                onClick={clearRecentSearches}
                className="text-[11px] text-[var(--text-muted)] hover:underline"
              >
                Clear
              </button>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {settings.recentSearches.map((term) => (
                <button
                  key={term}
                  type="button"
                  onClick={() => setQuery(term)}
                  className="px-2.5 py-1 rounded-lg bg-[var(--bg-elevated)] text-xs text-[var(--text-secondary)] flex items-center gap-1"
                >
                  <Clock className="w-3 h-3" />
                  <span>{term}</span>
                </button>
              ))}
            </div>
          </div>
        )}

        <p className="text-xs text-[var(--text-muted)] font-mono-num">
          {results.length} matching item{results.length === 1 ? '' : 's'}
        </p>

        <div className="space-y-1.5">
          {visibleItems.map((item) => (
            <MediaTile
              key={item.id}
              item={item}
              variant="list"
              isSelecting={isSelecting}
              isSelected={selectedIds.includes(item.id)}
              onOpen={(it) => {
                if (query.trim()) addRecentSearch(query);
                openMediaInPlayer(it, results);
              }}
              onToggleSelect={toggleSelectId}
              onStartDragSelect={(id) => toggleSelectId(id)}
              compact={settings.compactGrid}
            />
          ))}
        </div>

        {hasMore && <div ref={sentinelRef} className="h-14" />}
      </div>

      {isSelecting && (
        <div className="fixed bottom-3 left-3 right-3 z-40 p-2 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
          <button
            type="button"
            onClick={() =>
              shareMediaItems(
                results.filter((m) => selectedIds.includes(m.id)),
                'Search Results'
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
            <span className="text-[10px]">Fav</span>
          </button>
          <button
            type="button"
            onClick={() => {
              setSearchOpen(false);
              startMoveSelection(selectedIds);
            }}
            className="flex flex-col items-center gap-0.5 px-2 py-1"
          >
            <FolderInput className="w-4 h-4" />
            <span className="text-[10px]">Move</span>
          </button>
          <button
            type="button"
            onClick={() => {
              setSearchOpen(false);
              startCopySelection(selectedIds);
            }}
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
            <span className="text-[10px]">Safe</span>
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
