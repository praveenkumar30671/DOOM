import React, { useMemo, useState } from 'react';
import { Code2, Clock, FileText, Heart } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { MediaTile } from './MediaTile';

type DocsSubTab = 'all' | 'recent' | 'favorites' | 'code';

export const DocsHubView: React.FC = () => {
  const { items, settings, openMediaInPlayer, selectedIds, isSelecting, toggleSelectId } = useEdith();
  const [subTab, setSubTab] = useState<DocsSubTab>('all');

  const docAndCodeItems = useMemo(() => {
    return items.filter(
      (m) =>
        (m.mediaType === 'document' || m.mediaType === 'code') &&
        !m.isTrashed &&
        !m.isVaulted &&
        !settings.hiddenFolders.includes(m.folderId)
    );
  }, [items, settings.hiddenFolders]);

  const displayed = useMemo(() => {
    if (subTab === 'recent') {
      return [...docAndCodeItems]
        .filter((m) => m.lastPlayedAt > 0)
        .sort((a, b) => b.lastPlayedAt - a.lastPlayedAt);
    }
    if (subTab === 'favorites') {
      return docAndCodeItems.filter((m) => m.isFavorite);
    }
    if (subTab === 'code') {
      return docAndCodeItems.filter((m) => m.mediaType === 'code');
    }
    return [...docAndCodeItems].sort((a, b) => b.dateModified - a.dateModified);
  }, [docAndCodeItems, subTab]);

  const tabs: { id: DocsSubTab; label: string; icon: React.ReactNode }[] = [
    { id: 'all', label: 'All Docs', icon: <FileText className="w-3.5 h-3.5" /> },
    { id: 'recent', label: 'Recent', icon: <Clock className="w-3.5 h-3.5" /> },
    { id: 'favorites', label: 'Favorites', icon: <Heart className="w-3.5 h-3.5" /> },
    { id: 'code', label: 'Code', icon: <Code2 className="w-3.5 h-3.5" /> },
  ];

  return (
    <div className="pb-28">
      <header className="sticky top-12 z-20 bg-[var(--bg-canvas)]/95 backdrop-blur-md border-b border-[var(--border-subtle)] px-4 py-3 space-y-2.5">
        <div className="flex items-center justify-between">
          <div>
            <h1 className="font-display text-lg font-bold text-[var(--text-primary)]">
              Documents & Code
            </h1>
            <p className="text-[11px] text-[var(--text-muted)] font-mono-num">
              PDF · DOCX · DOC · TXT · MD · LOG · CSV · TSV · Code
            </p>
          </div>
        </div>

        <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
          {tabs.map((t) => (
            <button
              key={t.id}
              type="button"
              onClick={() => setSubTab(t.id)}
              className={`px-3 py-1.5 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap ${
                subTab === t.id
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
              }`}
            >
              {t.icon}
              <span>{t.label}</span>
            </button>
          ))}
        </div>
      </header>

      <div className="p-3 space-y-2">
        {displayed.length === 0 ? (
          <div className="py-16 text-center text-sm text-[var(--text-muted)]">
            {subTab === 'recent'
              ? 'Open any document or code file to see it in Recent Documents.'
              : subTab === 'favorites'
              ? 'Tap the heart on any document or code file to favorite it.'
              : 'No documents or code files imported yet.'}
          </div>
        ) : (
          displayed.map((item) => (
            <MediaTile
              key={item.id}
              item={item}
              variant="list"
              isSelecting={isSelecting}
              isSelected={selectedIds.includes(item.id)}
              onOpen={(it) => openMediaInPlayer(it, displayed)}
              onToggleSelect={toggleSelectId}
            />
          ))
        )}
      </div>
    </div>
  );
};
