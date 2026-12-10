import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Archive,
  ArrowLeft,
  ChevronRight,
  Copy,
  CreditCard,
  FileText,
  Film,
  Folder,
  FolderInput,
  FolderPlus,
  HardDrive,
  Heart,
  Image as ImageIcon,
  Lock,
  Music,
  Package,
  RefreshCw,
  Share2,
  ShieldCheck,
  Trash2,
  Usb,
} from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import {
  buildNativeMediaStreamUrl,
  copyNativeFiles,
  createNativeDirectory,
  listNativeDirectory,
  moveNativeFiles,
} from '../native/edithBridge';
import { DirectoryEntry, MediaItem, MediaType } from '../types/media';
import { formatBytes } from '../utils/sorting';
import { MediaTile } from './MediaTile';
import { VaultView } from './VaultView';
import { useWindowedItems } from '../hooks/useWindowedItems';

type CategoryKey = 'image' | 'video' | 'audio' | 'document' | 'apk' | 'archive';

export const FileManagerView: React.FC = () => {
  const {
    items,
    nativeAndroid,
    storageVolumes,
    allFilesAccess,
    refreshStorageVolumes,
    requestAllFilesPermission,
    importDirectory,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
    clearSelection,
    startMoveSelection,
    startCopySelection,
    moveClipboardIds,
    clipboardMode,
    cancelMoveSelection,
    executeMoveHere,
    toggleFavorite,
    moveToTrash,
    shareMediaItems,
    moveToVault,
    showToast,
  } = useEdith();

  const [activeCategory, setActiveCategory] = useState<CategoryKey | null>(null);
  const [browsingPath, setBrowsingPath] = useState<string | null>(null);
  const [dirEntries, setDirEntries] = useState<DirectoryEntry[]>([]);
  const [dirLoading, setDirLoading] = useState(false);
  const [selectedFsPaths, setSelectedFsPaths] = useState<string[]>([]);
  const [fsClipboard, setFsClipboard] = useState<{ mode: 'copy' | 'move'; paths: string[] } | null>(null);
  const [newFolderDraft, setNewFolderDraft] = useState('');
  const [showNewFolderInput, setShowNewFolderInput] = useState(false);
  const [privateSafeOpen, setPrivateSafeOpen] = useState(false);

  const activeItems = useMemo(
    () => items.filter((m) => !m.isTrashed && !m.isVaulted),
    [items]
  );

  const categoryCounts = useMemo(() => {
    const counts: Record<CategoryKey, number> = {
      image: 0,
      video: 0,
      audio: 0,
      document: 0,
      apk: 0,
      archive: 0,
    };
    for (const m of activeItems) {
      if (m.mediaType === 'image') counts.image++;
      else if (m.mediaType === 'video') counts.video++;
      else if (m.mediaType === 'audio') counts.audio++;
      else if (m.mediaType === 'document' || m.mediaType === 'code') counts.document++;
      else if (m.mediaType === 'apk') counts.apk++;
      else if (m.mediaType === 'archive') counts.archive++;
    }
    return counts;
  }, [activeItems]);

  const categoryItems = useMemo(() => {
    if (!activeCategory) return [];
    if (activeCategory === 'document') {
      return activeItems.filter((m) => m.mediaType === 'document' || m.mediaType === 'code');
    }
    return activeItems.filter((m) => m.mediaType === activeCategory);
  }, [activeCategory, activeItems]);

  const { visibleItems: visibleCategoryItems, hasMore, sentinelRef } = useWindowedItems(
    categoryItems,
    80,
    100,
    activeCategory || 'none'
  );

  const loadDirectory = useCallback(async (path: string) => {
    setDirLoading(true);
    setBrowsingPath(path);
    setSelectedFsPaths([]);
    if (nativeAndroid) {
      const res = await listNativeDirectory(path);
      setDirEntries(res.entries || []);
      setDirLoading(false);
    } else {
      // Web preview: synthesize virtual folder tree from imported relative paths
      const prefix = path.replace(/^\/storage\/emulated\/0\/?/, '');
      const folders = new Map<string, DirectoryEntry>();
      const files: DirectoryEntry[] = [];
      for (const m of activeItems) {
        const rel = m.relativePath;
        if (prefix && !rel.startsWith(prefix + '/') && rel !== prefix) continue;
        const remainder = prefix ? rel.slice(prefix.length + 1) : rel;
        const slashIdx = remainder.indexOf('/');
        if (slashIdx > 0) {
          const folderName = remainder.slice(0, slashIdx);
          const fullPath = `${path}/${folderName}`;
          const prev = folders.get(folderName);
          if (prev) {
            prev.childCount += 1;
          } else {
            folders.set(folderName, {
              name: folderName,
              path: fullPath,
              isDirectory: true,
              sizeBytes: 0,
              dateModified: m.dateModified,
              childCount: 1,
              mediaType: 'folder',
            });
          }
        } else if (remainder) {
          files.push({
            name: m.name,
            path: `${path}/${remainder}`,
            isDirectory: false,
            sizeBytes: m.sizeBytes,
            dateModified: m.dateModified,
            childCount: 0,
            mediaType: m.mediaType,
          });
        }
      }
      setDirEntries([
        ...Array.from(folders.values()).sort((a, b) => a.name.localeCompare(b.name)),
        ...files.sort((a, b) => a.name.localeCompare(b.name)),
      ]);
      setDirLoading(false);
    }
  }, [nativeAndroid, activeItems]);

  useEffect(() => {
    refreshStorageVolumes().catch(() => {});
  }, [refreshStorageVolumes]);

  if (privateSafeOpen) {
    return (
      <div className="space-y-3">
        <div className="px-4 pt-3 flex items-center gap-2">
          <button
            type="button"
            onClick={() => setPrivateSafeOpen(false)}
            className="min-w-[40px] min-h-[40px] rounded-xl bg-[var(--bg-elevated)] flex items-center justify-center"
            aria-label="Back to File Manager"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div>
            <h2 className="text-sm font-bold">Private Safe</h2>
            <p className="text-[11px] text-[var(--text-muted)]">6-Digit PIN Protected</p>
          </div>
        </div>
        <VaultView />
      </div>
    );
  }

  const internalVol = storageVolumes.find((v) => v.kind === 'internal');
  const removableVols = storageVolumes.filter((v) => v.kind === 'sdcard' || v.kind === 'otg');

  const categories: Array<{
    key: CategoryKey;
    label: string;
    icon: React.ReactNode;
    accent: string;
  }> = [
    { key: 'image', label: 'Photos', icon: <ImageIcon className="w-5 h-5" />, accent: 'text-emerald-400 bg-emerald-500/15' },
    { key: 'video', label: 'Videos', icon: <Film className="w-5 h-5" />, accent: 'text-sky-400 bg-sky-500/15' },
    { key: 'audio', label: 'Audio', icon: <Music className="w-5 h-5" />, accent: 'text-violet-400 bg-violet-500/15' },
    { key: 'document', label: 'Documents', icon: <FileText className="w-5 h-5" />, accent: 'text-amber-400 bg-amber-500/15' },
    { key: 'apk', label: 'APKs', icon: <Package className="w-5 h-5" />, accent: 'text-lime-400 bg-lime-500/15' },
    { key: 'archive', label: 'Archives', icon: <Archive className="w-5 h-5" />, accent: 'text-cyan-400 bg-cyan-500/15' },
  ];

  // Directory Browser Subview
  if (browsingPath) {
    const parentPath = browsingPath.includes('/')
      ? browsingPath.slice(0, browsingPath.lastIndexOf('/')) || null
      : null;

    const handleOpenEntry = (entry: DirectoryEntry) => {
      if (selectedFsPaths.length > 0) {
        setSelectedFsPaths((prev) =>
          prev.includes(entry.path) ? prev.filter((p) => p !== entry.path) : [...prev, entry.path]
        );
        return;
      }
      if (entry.isDirectory) {
        loadDirectory(entry.path);
        return;
      }
      // Open matching item in Doom's media/doc viewer, or build direct on-the-fly entry for instant playback/reading
      const match = activeItems.find((m) => m.filePath === entry.path);
      if (match) {
        openMediaInPlayer(match, [match]);
      } else {
        const tempType: MediaType =
          entry.mediaType === 'folder' || entry.mediaType === 'other'
            ? 'document'
            : (entry.mediaType as MediaType);
        const directItem: MediaItem = {
          id: `fs_${entry.path}`,
          name: entry.name,
          mimeType: '*/*',
          mediaType: tempType,
          folderId: `loc:FS:${browsingPath.split('/').pop() || 'Folder'}`,
          folderName: browsingPath.split('/').pop() || 'Folder',
          parentGroup: 'Storage',
          isSystemFolder: false,
          relativePath: entry.path,
          filePath: entry.path,
          objectUrl: buildNativeMediaStreamUrl(entry.path),
          sizeBytes: entry.sizeBytes,
          durationMs: 0,
          width: 0,
          height: 0,
          dateAdded: entry.dateModified,
          dateModified: entry.dateModified,
          lastPositionMs: 0,
          lastPlayedAt: 0,
          isFavorite: false,
          isTrashed: false,
          trashedAtMs: null,
          expiresAtMs: null,
          isVaulted: false,
          sourceKind: 'native',
        };
        openMediaInPlayer(directItem, [directItem]);
      }
    };

    const handleCreateFolder = async (e: React.FormEvent) => {
      e.preventDefault();
      if (!newFolderDraft.trim()) return;
      const ok = nativeAndroid
        ? await createNativeDirectory(browsingPath, newFolderDraft.trim())
        : true;
      if (ok) {
        showToast(`Created ${newFolderDraft.trim()}`);
        setNewFolderDraft('');
        setShowNewFolderInput(false);
        loadDirectory(browsingPath);
      }
    };

    const handlePasteFsHere = async () => {
      if (!fsClipboard) return;
      const count = nativeAndroid
        ? fsClipboard.mode === 'copy'
          ? await copyNativeFiles(fsClipboard.paths, browsingPath)
          : await moveNativeFiles(fsClipboard.paths, browsingPath)
        : fsClipboard.paths.length;
      showToast(`${fsClipboard.mode === 'copy' ? 'Copied' : 'Moved'} ${count} item(s)`);
      setFsClipboard(null);
      loadDirectory(browsingPath);
    };

    return (
      <div className="px-3 pt-3 pb-24 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            <button
              type="button"
              onClick={() => {
                if (!parentPath || browsingPath === '/storage/emulated/0') {
                  setBrowsingPath(null);
                } else {
                  loadDirectory(parentPath);
                }
              }}
              aria-label="Go up directory"
              className="min-w-[40px] min-h-[40px] rounded-xl bg-[var(--bg-elevated)] flex items-center justify-center shrink-0"
            >
              <ArrowLeft className="w-5 h-5" />
            </button>
            <div className="min-w-0">
              <p className="text-xs font-bold truncate">{browsingPath.split('/').pop() || 'Storage'}</p>
              <p className="text-[11px] font-mono-num text-[var(--text-muted)] truncate">{browsingPath}</p>
            </div>
          </div>

          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => setShowNewFolderInput((v) => !v)}
              className="min-w-[38px] min-h-[38px] rounded-xl bg-[var(--bg-elevated)] flex items-center justify-center"
              aria-label="New folder"
              title="New Folder"
            >
              <FolderPlus className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => loadDirectory(browsingPath)}
              className="min-w-[38px] min-h-[38px] rounded-xl bg-[var(--bg-elevated)] flex items-center justify-center"
              aria-label="Refresh directory"
            >
              <RefreshCw className={`w-4 h-4 ${dirLoading ? 'animate-spin' : ''}`} />
            </button>
          </div>
        </div>

        {showNewFolderInput && (
          <form onSubmit={handleCreateFolder} className="flex gap-2">
            <input
              type="text"
              value={newFolderDraft}
              onChange={(e) => setNewFolderDraft(e.target.value)}
              placeholder="Folder name..."
              className="flex-1 px-3 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs"
            />
            <button
              type="submit"
              className="px-3.5 py-2 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold"
            >
              Create
            </button>
          </form>
        )}

        {moveClipboardIds.length > 0 && (
          <div className="p-3 rounded-xl bg-blue-600 text-white flex items-center justify-between gap-2">
            <span className="text-xs font-semibold">
              {clipboardMode === 'copy' ? 'Copy' : 'Move'} {moveClipboardIds.length} selected file(s) here
            </span>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={cancelMoveSelection}
                className="px-2.5 py-1 rounded-lg bg-white/20 text-xs font-semibold"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  const dirName = browsingPath.split('/').pop() || 'Folder';
                  executeMoveHere(`loc:FS:${dirName}`, dirName, 'Storage', false, browsingPath);
                }}
                className="px-3 py-1 rounded-lg bg-white text-blue-700 text-xs font-bold"
              >
                {clipboardMode === 'copy' ? 'Copy Here' : 'Move Here'}
              </button>
            </div>
          </div>
        )}

        {fsClipboard && (
          <div className="p-3 rounded-xl bg-sky-600 text-white flex items-center justify-between gap-2">
            <span className="text-xs font-semibold">
              {fsClipboard.mode === 'copy' ? 'Copy' : 'Move'} {fsClipboard.paths.length} item(s)
            </span>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setFsClipboard(null)}
                className="px-2.5 py-1 rounded-lg bg-white/20 text-xs font-semibold"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handlePasteFsHere}
                className="px-3 py-1 rounded-lg bg-white text-sky-700 text-xs font-bold"
              >
                Paste Here
              </button>
            </div>
          </div>
        )}

        {dirEntries.length === 0 ? (
          <div className="py-16 px-4 text-center space-y-3 text-xs text-[var(--text-muted)]">
            <p>
              {nativeAndroid && !allFilesAccess
                ? 'Grant All Files Access to browse raw system, SD Card & USB OTG directories.'
                : 'This directory is empty.'}
            </p>
            {nativeAndroid && !allFilesAccess && (
              <button
                type="button"
                onClick={requestAllFilesPermission}
                className="px-4 py-2 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] font-semibold"
              >
                Enable All Files Access
              </button>
            )}
          </div>
        ) : (
          <div className="space-y-1.5">
            {dirEntries.map((entry) => {
              const checked = selectedFsPaths.includes(entry.path);
              return (
                <div
                  key={entry.path}
                  onClick={() => handleOpenEntry(entry)}
                  onContextMenu={(e) => {
                    e.preventDefault();
                    setSelectedFsPaths((prev) =>
                      prev.includes(entry.path) ? prev : [...prev, entry.path]
                    );
                  }}
                  className={`flex items-center justify-between gap-3 px-3 py-2.5 rounded-xl border cursor-pointer ${
                    checked
                      ? 'border-[var(--accent-primary)] bg-[var(--accent-primary)]/10'
                      : 'border-[var(--border-subtle)] bg-[var(--bg-surface)] hover:bg-[var(--bg-elevated)]'
                  }`}
                >
                  <div className="flex items-center gap-3 min-w-0">
                    {entry.isDirectory ? (
                      <Folder className="w-5 h-5 text-amber-400 shrink-0" />
                    ) : (
                      <FileText className="w-5 h-5 text-sky-400 shrink-0" />
                    )}
                    <div className="min-w-0">
                      <p className="text-sm font-medium truncate">{entry.name}</p>
                      <p className="text-[11px] text-[var(--text-muted)] font-mono-num">
                        {entry.isDirectory
                          ? `${entry.childCount} items`
                          : formatBytes(entry.sizeBytes)}
                      </p>
                    </div>
                  </div>
                  <ChevronRight className="w-4 h-4 text-[var(--text-muted)] shrink-0" />
                </div>
              );
            })}
          </div>
        )}

        {selectedFsPaths.length > 0 && (
          <div className="fixed bottom-3 left-3 right-3 z-40 p-2.5 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
            <button
              type="button"
              onClick={() => {
                setFsClipboard({ mode: 'copy', paths: selectedFsPaths });
                setSelectedFsPaths([]);
              }}
              className="flex flex-col items-center gap-0.5 text-xs"
            >
              <Copy className="w-4 h-4" />
              <span className="text-[10px]">Copy</span>
            </button>
            <button
              type="button"
              onClick={() => {
                setFsClipboard({ mode: 'move', paths: selectedFsPaths });
                setSelectedFsPaths([]);
              }}
              className="flex flex-col items-center gap-0.5 text-xs"
            >
              <FolderInput className="w-4 h-4" />
              <span className="text-[10px]">Move</span>
            </button>
            <button
              type="button"
              onClick={() => setSelectedFsPaths([])}
              className="text-xs font-semibold text-[var(--text-muted)]"
            >
              Cancel
            </button>
          </div>
        )}
      </div>
    );
  }

  // Category Filtered Browser Subview
  if (activeCategory) {
    const label = categories.find((c) => c.key === activeCategory)?.label || 'Files';
    return (
      <div className="px-3 pt-3 pb-24 space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                clearSelection();
                setActiveCategory(null);
              }}
              aria-label="Back to File Manager"
              className="min-w-[40px] min-h-[40px] rounded-xl bg-[var(--bg-elevated)] flex items-center justify-center"
            >
              <ArrowLeft className="w-5 h-5" />
            </button>
            <div>
              <h2 className="text-base font-bold">{label}</h2>
              <p className="text-[11px] font-mono-num text-[var(--text-muted)]">
                {categoryItems.length} files
              </p>
            </div>
          </div>
          {isSelecting && (
            <button
              type="button"
              onClick={clearSelection}
              className="text-xs font-semibold text-[var(--accent-primary)]"
            >
              Clear ({selectedIds.length})
            </button>
          )}
        </div>

        <div className="space-y-2">
          {visibleCategoryItems.map((item: MediaItem) => (
            <MediaTile
              key={item.id}
              item={item}
              variant="list"
              isSelecting={isSelecting}
              isSelected={selectedIds.includes(item.id)}
              onOpen={(it) => openMediaInPlayer(it, categoryItems)}
              onToggleSelect={toggleSelectId}
              onStartDragSelect={(id) => toggleSelectId(id)}
            />
          ))}
          {hasMore && <div ref={sentinelRef} className="h-12" />}
        </div>

        {isSelecting && (
          <div className="fixed bottom-3 left-3 right-3 z-40 p-2 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
            <button
              type="button"
              onClick={() => shareMediaItems(categoryItems.filter((m) => selectedIds.includes(m.id)), label)}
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
              <span className="text-[10px]">Favorite</span>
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
  }

  // Main File Manager Dashboard
  const internalPct =
    internalVol && internalVol.totalBytes > 0
      ? Math.min(100, Math.round((internalVol.usedBytes / internalVol.totalBytes) * 100))
      : 0;

  return (
    <div className="px-4 pt-3 pb-16 space-y-5">
      {/* All-Files Access banner if Android 11+ permission not yet enabled */}
      {nativeAndroid && !allFilesAccess && (
        <div className="p-3 rounded-2xl bg-[var(--bg-surface)] border border-sky-500/40 flex items-center justify-between gap-3">
          <div className="min-w-0">
            <p className="text-xs font-bold">Enable Full File Manager Access</p>
            <p className="text-[11px] text-[var(--text-muted)]">
              Required to browse, copy, and move files across Internal, SD Card & USB OTG folders.
            </p>
          </div>
          <button
            type="button"
            onClick={requestAllFilesPermission}
            className="px-3 py-1.5 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold shrink-0"
          >
            Enable
          </button>
        </div>
      )}

      {/* Horizontal Internal Storage Bar + SD Card / OTG Volumes */}
      <section className="space-y-2.5">
        <button
          type="button"
          onClick={() => loadDirectory(internalVol?.path || '/storage/emulated/0')}
          className="w-full p-4 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] text-left space-y-2.5 hover:bg-[var(--bg-elevated)] transition-colors"
        >
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2.5">
              <div className="w-10 h-10 rounded-xl bg-sky-500/15 text-sky-400 flex items-center justify-center">
                <HardDrive className="w-5 h-5" />
              </div>
              <div>
                <p className="text-sm font-bold">Internal Storage</p>
                <p className="text-xs text-[var(--text-muted)] font-mono-num">
                  {internalVol
                    ? `${formatBytes(internalVol.usedBytes)} / ${formatBytes(internalVol.totalBytes)} · ${formatBytes(internalVol.freeBytes)} free`
                    : `${activeItems.length} indexed items`}
                </p>
              </div>
            </div>
            <ChevronRight className="w-5 h-5 text-[var(--text-muted)]" />
          </div>
          <div className="h-2.5 w-full rounded-full bg-[var(--bg-elevated)] overflow-hidden">
            <div
              className="h-full rounded-full bg-sky-400 shadow-[0_0_8px_#38bdf8]"
              style={{ width: `${Math.max(4, internalPct)}%` }}
            />
          </div>
        </button>

        {/* SD Card & USB OTG Cards */}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
          {removableVols.map((vol) => (
            <button
              key={vol.id}
              type="button"
              onClick={() => loadDirectory(vol.path)}
              className="p-3.5 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex items-center justify-between gap-3 text-left hover:bg-[var(--bg-elevated)]"
            >
              <div className="flex items-center gap-2.5 min-w-0">
                <div className="w-9 h-9 rounded-xl bg-emerald-500/15 text-emerald-400 flex items-center justify-center shrink-0">
                  {vol.kind === 'otg' ? <Usb className="w-4 h-4" /> : <CreditCard className="w-4 h-4" />}
                </div>
                <div className="min-w-0">
                  <p className="text-xs font-bold truncate">{vol.name}</p>
                  <p className="text-[11px] font-mono-num text-[var(--text-muted)]">
                    {formatBytes(vol.usedBytes)} / {formatBytes(vol.totalBytes)}
                  </p>
                </div>
              </div>
              <ChevronRight className="w-4 h-4 text-[var(--text-muted)] shrink-0" />
            </button>
          ))}

          {/* Mount OTG / External SAF Drive button */}
          <button
            type="button"
            onClick={importDirectory}
            className="p-3.5 rounded-2xl bg-[var(--bg-surface)] border border-dashed border-[var(--border-subtle)] flex items-center justify-between gap-3 text-left hover:bg-[var(--bg-elevated)]"
          >
            <div className="flex items-center gap-2.5 min-w-0">
              <div className="w-9 h-9 rounded-xl bg-[var(--bg-elevated)] text-[var(--text-secondary)] flex items-center justify-center shrink-0">
                <Usb className="w-4 h-4" />
              </div>
              <div className="min-w-0">
                <p className="text-xs font-bold">Mount SD Card / USB OTG Folder</p>
                <p className="text-[11px] text-[var(--text-muted)]">
                  Tap to grant access to an external or OTG memory drive
                </p>
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--text-muted)] shrink-0" />
          </button>
        </div>
      </section>

      {/* File Categories Grid */}
      <section className="space-y-2.5">
        <h2 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-muted)]">
          Categories
        </h2>
        <div className="grid grid-cols-3 gap-2.5">
          {categories.map((cat) => (
            <button
              key={cat.key}
              type="button"
              onClick={() => setActiveCategory(cat.key)}
              className="p-3.5 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex flex-col items-start gap-2 hover:bg-[var(--bg-elevated)] transition-colors text-left"
            >
              <div className={`w-9 h-9 rounded-xl flex items-center justify-center ${cat.accent}`}>
                {cat.icon}
              </div>
              <div>
                <p className="text-xs font-bold text-[var(--text-primary)]">{cat.label}</p>
                <p className="text-[11px] font-mono-num text-[var(--text-muted)]">
                  {categoryCounts[cat.key]} files
                </p>
              </div>
            </button>
          ))}
        </div>
      </section>

      {/* Bottom Private Safe (6-Digit PIN Protected) */}
      <section className="pt-2">
        <button
          type="button"
          onClick={() => setPrivateSafeOpen(true)}
          className="w-full p-4 rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] flex items-center justify-between hover:bg-[var(--bg-elevated)] transition-colors"
        >
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-xl bg-indigo-500/15 text-indigo-400 flex items-center justify-center">
              <ShieldCheck className="w-5 h-5" />
            </div>
            <div className="text-left">
              <p className="text-sm font-bold text-[var(--text-primary)]">Private Safe</p>
              <p className="text-xs text-[var(--text-muted)]">
                Protected by 6-digit PIN · Opens in Doom structure
              </p>
            </div>
          </div>
          <ChevronRight className="w-5 h-5 text-[var(--text-muted)]" />
        </button>
      </section>
    </div>
  );
};
