import React, { useMemo } from 'react';
import {
  ArrowLeft,
  ChevronRight,
  Copy,
  FileText,
  HardDrive,
  History,
  ListMusic,
  Lock,
  Settings,
  Sliders,
  Trash2,
} from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { DocsHubView } from './DocsHubView';
import { MediaTile } from './MediaTile';
import { PlaylistsView } from './PlaylistsView';
import { VaultView } from './VaultView';

export const LibraryHubView: React.FC = () => {
  const {
    items,
    playlists,
    librarySection,
    setLibrarySection,
    setOpenTrashView,
    setSettingsOpen,
    setStorageOpen,
    setDuplicatesOpen,
    setEqualizerOpen,
    openMediaInPlayer,
    clearWatchHistory,
    selectedIds,
    isSelecting,
    toggleSelectId,
  } = useEdith();

  const activeItems = useMemo(
    () => items.filter((m) => !m.isTrashed && !m.isVaulted),
    [items]
  );

  const historyItems = useMemo(
    () =>
      activeItems
        .filter((m) => m.lastPlayedAt > 0)
        .sort((a, b) => b.lastPlayedAt - a.lastPlayedAt),
    [activeItems]
  );

  const docCount = useMemo(
    () => activeItems.filter((m) => m.mediaType === 'document' || m.mediaType === 'code').length,
    [activeItems]
  );

  const vaultCount = useMemo(
    () => items.filter((m) => m.isVaulted && !m.isTrashed).length,
    [items]
  );

  const trashCount = useMemo(
    () => items.filter((m) => m.isTrashed).length,
    [items]
  );

  if (librarySection === 'playlists') {
    return (
      <div>
        <div className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-3 h-12 flex items-center gap-2">
          <button
            type="button"
            onClick={() => setLibrarySection('overview')}
            className="p-2 rounded-xl hover:bg-[var(--bg-elevated)] flex items-center gap-1.5 text-xs font-semibold"
          >
            <ArrowLeft className="w-4 h-4" />
            <span>Library</span>
          </button>
        </div>
        <PlaylistsView />
      </div>
    );
  }

  if (librarySection === 'docs') {
    return (
      <div>
        <div className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-3 h-12 flex items-center gap-2">
          <button
            type="button"
            onClick={() => setLibrarySection('overview')}
            className="p-2 rounded-xl hover:bg-[var(--bg-elevated)] flex items-center gap-1.5 text-xs font-semibold"
          >
            <ArrowLeft className="w-4 h-4" />
            <span>Library</span>
          </button>
        </div>
        <DocsHubView />
      </div>
    );
  }

  if (librarySection === 'vault') {
    return (
      <div>
        <div className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-3 h-12 flex items-center gap-2">
          <button
            type="button"
            onClick={() => setLibrarySection('overview')}
            className="p-2 rounded-xl hover:bg-[var(--bg-elevated)] flex items-center gap-1.5 text-xs font-semibold"
          >
            <ArrowLeft className="w-4 h-4" />
            <span>Library</span>
          </button>
        </div>
        <VaultView />
      </div>
    );
  }

  if (librarySection === 'history') {
    return (
      <div className="pb-28">
        <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-3 h-14 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setLibrarySection('overview')}
              className="p-2 rounded-xl hover:bg-[var(--bg-elevated)]"
            >
              <ArrowLeft className="w-5 h-5" />
            </button>
            <div>
              <h1 className="font-display text-base font-bold">Watch & Play History</h1>
              <p className="text-[11px] text-[var(--text-muted)] font-mono-num">
                {historyItems.length} recently played
              </p>
            </div>
          </div>
          {historyItems.length > 0 && (
            <button
              type="button"
              onClick={clearWatchHistory}
              className="px-3 py-1.5 rounded-xl bg-rose-500/15 text-rose-400 text-xs font-semibold"
            >
              Clear History
            </button>
          )}
        </header>

        <div className="p-3 space-y-2">
          {historyItems.length === 0 ? (
            <div className="py-16 text-center text-sm text-[var(--text-muted)]">
              No watch or audio playback history yet.
            </div>
          ) : (
            historyItems.map((item) => (
              <MediaTile
                key={item.id}
                item={item}
                variant="list"
                isSelecting={isSelecting}
                isSelected={selectedIds.includes(item.id)}
                onOpen={(it) => openMediaInPlayer(it, historyItems)}
                onToggleSelect={toggleSelectId}
              />
            ))
          )}
        </div>
      </div>
    );
  }

  const cards = [
    {
      id: 'playlists' as const,
      title: 'Playlists & Favorites',
      subtitle: `${playlists.length} playlists · ${activeItems.filter((m) => m.isFavorite).length} favorites`,
      icon: <ListMusic className="w-5 h-5 text-blue-400" />,
      onClick: () => setLibrarySection('playlists'),
    },
    {
      id: 'history' as const,
      title: 'Watch & Play History',
      subtitle: `${historyItems.length} recently played`,
      icon: <History className="w-5 h-5 text-emerald-400" />,
      onClick: () => setLibrarySection('history'),
    },
    {
      id: 'docs' as const,
      title: 'Documents & Code',
      subtitle: `${docCount} offline files (PDF, DOCX, MD, Code)`,
      icon: <FileText className="w-5 h-5 text-amber-400" />,
      onClick: () => setLibrarySection('docs'),
    },
    {
      id: 'vault' as const,
      title: 'Protected Vault',
      subtitle: `${vaultCount} hidden files`,
      icon: <Lock className="w-5 h-5 text-violet-400" />,
      onClick: () => setLibrarySection('vault'),
    },
    {
      id: 'trash' as const,
      title: 'Recently Deleted',
      subtitle: `${trashCount} items · 30-day retention`,
      icon: <Trash2 className="w-5 h-5 text-rose-400" />,
      onClick: () => setOpenTrashView(true),
    },
  ];

  return (
    <div className="pb-28">
      <header className="sticky top-0 z-30 bg-[var(--bg-canvas)]/90 backdrop-blur-md border-b border-[var(--border-subtle)] px-4 h-14 flex items-center justify-between">
        <h1 className="font-display text-lg font-bold text-[var(--text-primary)]">Library</h1>
        <button
          type="button"
          onClick={() => setSettingsOpen(true)}
          aria-label="Open Settings"
          className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)]"
        >
          <Settings className="w-5 h-5" />
        </button>
      </header>

      <div className="p-4 space-y-3">
        {cards.map((c) => (
          <button
            key={c.id}
            type="button"
            onClick={c.onClick}
            className="w-full p-4 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex items-center justify-between hover:bg-[var(--bg-elevated)] transition-colors text-left"
          >
            <div className="flex items-center gap-3.5 min-w-0">
              <div className="w-11 h-11 rounded-xl bg-[var(--bg-elevated)] flex items-center justify-center shrink-0">
                {c.icon}
              </div>
              <div className="min-w-0">
                <p className="text-sm font-semibold text-[var(--text-primary)]">{c.title}</p>
                <p className="text-xs text-[var(--text-muted)] truncate">{c.subtitle}</p>
              </div>
            </div>
            <ChevronRight className="w-5 h-5 text-[var(--text-muted)] shrink-0" />
          </button>
        ))}

        <div className="pt-2 grid grid-cols-3 gap-2">
          <button
            type="button"
            onClick={() => setStorageOpen(true)}
            className="p-3 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex flex-col items-center gap-1.5 text-xs font-semibold"
          >
            <HardDrive className="w-5 h-5 text-emerald-400" />
            <span>Storage</span>
          </button>
          <button
            type="button"
            onClick={() => setDuplicatesOpen(true)}
            className="p-3 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex flex-col items-center gap-1.5 text-xs font-semibold"
          >
            <Copy className="w-5 h-5 text-violet-400" />
            <span>Duplicates</span>
          </button>
          <button
            type="button"
            onClick={() => setEqualizerOpen(true)}
            className="p-3 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex flex-col items-center gap-1.5 text-xs font-semibold"
          >
            <Sliders className="w-5 h-5 text-blue-400" />
            <span>5-Band EQ</span>
          </button>
        </div>
      </div>
    </div>
  );
};
