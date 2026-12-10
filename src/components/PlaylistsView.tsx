import React, { useMemo, useState } from 'react';
import { ArrowDown, ArrowUp, Heart, ListMusic, Plus, Trash2, X } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { MediaTile } from './MediaTile';

export const PlaylistsView: React.FC = () => {
  const {
    items,
    playlists,
    createPlaylist,
    deletePlaylist,
    removeItemFromPlaylist,
    reorderPlaylistItems,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
  } = useEdith();

  const [newName, setNewName] = useState('');
  const [activePlaylistId, setActivePlaylistId] = useState<string | null>(null);

  const favorites = useMemo(
    () => items.filter((m) => m.isFavorite && !m.isTrashed && !m.isVaulted),
    [items]
  );

  const activePlaylist = playlists.find((p) => p.id === activePlaylistId) || null;
  const activePlaylistItems = useMemo(() => {
    if (!activePlaylist) return [];
    const map = new Map(items.map((i) => [i.id, i]));
    return activePlaylist.itemIds
      .map((id) => map.get(id))
      .filter((m): m is NonNullable<typeof m> => Boolean(m && !m.isTrashed && !m.isVaulted));
  }, [activePlaylist, items]);

  return (
    <div className="pb-28">
      <header className="sticky top-12 z-20 bg-[var(--bg-canvas)]/90 backdrop-blur-md border-b border-[var(--border-subtle)] px-4 h-12 flex items-center justify-between">
        <h1 className="font-display text-lg font-bold text-[var(--text-primary)]">
          Playlists & Favorites
        </h1>
      </header>

      <div className="p-4 space-y-6">
        <section className="space-y-2.5">
          <div className="flex items-center gap-2">
            <Heart className="w-4 h-4 text-rose-500 fill-rose-500" />
            <h2 className="text-sm font-bold text-[var(--text-primary)]">
              Favorites ({favorites.length})
            </h2>
          </div>
          {favorites.length === 0 ? (
            <p className="text-xs text-[var(--text-muted)]">
              Tap the heart icon on any video, photo, audio, or document to favorite it.
            </p>
          ) : (
            <div className="grid grid-cols-3 sm:grid-cols-4 md:grid-cols-6 gap-2">
              {favorites.map((item) => (
                <MediaTile
                  key={item.id}
                  item={item}
                  isSelecting={isSelecting}
                  isSelected={selectedIds.includes(item.id)}
                  onOpen={(it) => openMediaInPlayer(it, favorites)}
                  onToggleSelect={toggleSelectId}
                />
              ))}
            </div>
          )}
        </section>

        <hr className="border-[var(--border-subtle)]" />

        <section className="space-y-3">
          <h2 className="text-sm font-bold text-[var(--text-primary)]">Custom Playlists</h2>

          <form
            onSubmit={async (e) => {
              e.preventDefault();
              if (!newName.trim()) return;
              await createPlaylist(newName);
              setNewName('');
            }}
            className="flex gap-2"
          >
            <input
              type="text"
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="New playlist name..."
              className="flex-1 px-3.5 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-sm text-[var(--text-primary)]"
            />
            <button
              type="submit"
              className="px-4 py-2 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-sm font-semibold flex items-center gap-1.5"
            >
              <Plus className="w-4 h-4" />
              <span>Create</span>
            </button>
          </form>

          <div className="space-y-2">
            {playlists.map((pl) => (
              <div
                key={pl.id}
                className={`p-3 rounded-xl border flex items-center justify-between ${
                  activePlaylistId === pl.id
                    ? 'border-[var(--accent-primary)] bg-[var(--accent-primary)]/10'
                    : 'border-[var(--border-subtle)] bg-[var(--bg-surface)]'
                }`}
              >
                <button
                  type="button"
                  onClick={() =>
                    setActivePlaylistId(activePlaylistId === pl.id ? null : pl.id)
                  }
                  className="flex items-center gap-3 text-left flex-1 min-w-0"
                >
                  <ListMusic className="w-5 h-5 text-[var(--accent-primary)] shrink-0" />
                  <div className="min-w-0">
                    <p className="text-sm font-semibold text-[var(--text-primary)] truncate">
                      {pl.name}
                    </p>
                    <p className="text-xs text-[var(--text-muted)] font-mono-num">
                      {pl.itemIds.length} items
                    </p>
                  </div>
                </button>
                <button
                  type="button"
                  onClick={() => deletePlaylist(pl.id)}
                  aria-label="Delete playlist"
                  className="p-2 text-rose-400 hover:bg-rose-500/10 rounded-lg"
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            ))}
          </div>

          {activePlaylist && (
            <div className="space-y-2 pt-2">
              <p className="text-xs font-semibold text-[var(--text-muted)]">
                {activePlaylist.name} Queue
              </p>
              {activePlaylistItems.length === 0 ? (
                <p className="text-xs text-[var(--text-muted)]">
                  Select files inside any folder and tap Playlist to add items.
                </p>
              ) : (
                activePlaylistItems.map((item, idx) => (
                  <div key={item.id} className="flex items-center gap-1.5">
                    <div className="flex-1 min-w-0">
                      <MediaTile
                        item={item}
                        variant="list"
                        isSelecting={false}
                        isSelected={false}
                        onOpen={(it) => openMediaInPlayer(it, activePlaylistItems)}
                        onToggleSelect={() => {}}
                      />
                    </div>
                    <div className="flex flex-col gap-1 shrink-0">
                      <button
                        type="button"
                        disabled={idx === 0}
                        onClick={() => reorderPlaylistItems(activePlaylist.id, idx, idx - 1)}
                        aria-label="Move item up"
                        className="p-1.5 rounded-lg bg-[var(--bg-elevated)] disabled:opacity-30"
                      >
                        <ArrowUp className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        disabled={idx === activePlaylistItems.length - 1}
                        onClick={() => reorderPlaylistItems(activePlaylist.id, idx, idx + 1)}
                        aria-label="Move item down"
                        className="p-1.5 rounded-lg bg-[var(--bg-elevated)] disabled:opacity-30"
                      >
                        <ArrowDown className="w-3.5 h-3.5" />
                      </button>
                    </div>
                    <button
                      type="button"
                      onClick={() => removeItemFromPlaylist(activePlaylist.id, item.id)}
                      aria-label="Remove from playlist"
                      className="p-2 rounded-lg text-rose-400 hover:bg-rose-500/10 shrink-0"
                    >
                      <X className="w-4 h-4" />
                    </button>
                  </div>
                ))
              )}
            </div>
          )}
        </section>
      </div>
    </div>
  );
};
