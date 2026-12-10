/**
 * @license
 * SPDX-License-Identifier: Apache-2.0
 */

import React, { useEffect, useRef } from 'react';
import { EdithProvider, useEdith } from './context/EdithContext';
import { AppLockScreen } from './components/AppLockScreen';
import { DuplicatesModal } from './components/DuplicatesModal';
import { EqualizerModal } from './components/EqualizerModal';
import { FolderDetailView } from './components/FolderDetailView';
import { HomeView } from './components/HomeView';
import { MediaPlayerModal } from './components/MediaPlayerModal';
import { MiniPlayer } from './components/MiniPlayer';
import { RecentlyDeletedView } from './components/RecentlyDeletedView';
import { SearchView } from './components/SearchView';
import { SettingsModal } from './components/SettingsModal';
import { StorageModal } from './components/StorageModal';

const DoomShell: React.FC = () => {
  const {
    openFolderId,
    openTrashView,
    searchOpen,
    importFiles,
    toasts,
  } = useEdith();

  const homeScrollYRef = useRef(0);
  const showingHome = !openTrashView && !searchOpen && !openFolderId;
  const wasShowingHomeRef = useRef(true);

  useEffect(() => {
    if (wasShowingHomeRef.current && !showingHome) {
      homeScrollYRef.current = window.scrollY;
    } else if (!wasShowingHomeRef.current && showingHome) {
      const targetY = homeScrollYRef.current;
      window.requestAnimationFrame(() => {
        window.scrollTo({ top: targetY, behavior: 'auto' });
      });
    }
    wasShowingHomeRef.current = showingHome;
  }, [showingHome]);

  const handleDrop = (e: React.DragEvent) => {
    e.preventDefault();
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      importFiles(e.dataTransfer.files);
    }
  };

  return (
    <div
      className="min-h-screen bg-[var(--bg-canvas)] text-[var(--text-primary)]"
      onDragOver={(e) => e.preventDefault()}
      onDrop={handleDrop}
    >
      <main className="max-w-7xl mx-auto">
        <div className={showingHome ? 'block' : 'hidden'}>
          <HomeView />
        </div>
        {openTrashView ? (
          <RecentlyDeletedView />
        ) : searchOpen ? (
          <SearchView />
        ) : openFolderId ? (
          <FolderDetailView />
        ) : null}
      </main>

      <MiniPlayer />
      <MediaPlayerModal />
      <SettingsModal />
      <EqualizerModal />
      <DuplicatesModal />
      <StorageModal />
      <AppLockScreen />

      {/* Toast Stack */}
      {toasts.length > 0 && (
        <div className="fixed top-14 left-1/2 -translate-x-1/2 z-[70] flex flex-col gap-1.5 pointer-events-none">
          {toasts.map((t) => (
            <div
              key={t.id}
              className="px-4 py-2 rounded-xl bg-slate-900/95 text-white text-xs font-medium shadow-lg border border-white/10 whitespace-nowrap"
            >
              {t.text}
            </div>
          ))}
        </div>
      )}
    </div>
  );
};

export default function App() {
  return (
    <EdithProvider>
      <DoomShell />
    </EdithProvider>
  );
}
