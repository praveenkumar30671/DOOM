import React, { useState } from 'react';
import {
  BatteryCharging,
  Copy,
  Eye,
  HardDrive,
  Lock,
  Sliders,
  Sparkles,
  Trash2,
  X,
} from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import {
  HomeLayout,
  LockScreenMediaMode,
  SortOption,
  ThemeMode,
  TopZoneFilter,
} from '../types/media';

const ToggleRow: React.FC<{
  title: string;
  subtitle: string;
  checked: boolean;
  onToggle: () => void;
}> = ({ title, subtitle, checked, onToggle }) => (
  <div className="flex items-center justify-between gap-3">
    <div className="min-w-0">
      <p className="text-sm font-medium">{title}</p>
      <p className="text-xs text-[var(--text-muted)]">{subtitle}</p>
    </div>
    <button
      type="button"
      onClick={onToggle}
      style={{
        backgroundColor: checked ? 'var(--toggle-on)' : 'var(--toggle-off)',
      }}
      className="w-12 h-7 rounded-full p-1 transition-colors shrink-0 border border-black/15"
    >
      <div
        className={`w-5 h-5 rounded-full bg-white shadow transition-transform ${
          checked ? 'translate-x-5' : 'translate-x-0'
        }`}
      />
    </button>
  </div>
);

export const SettingsModal: React.FC = () => {
  const {
    settingsOpen,
    setSettingsOpen,
    settings,
    updateSettings,
    setTopZoneSection,
    toggleFolderHidden,
    clearCache,
    seedTestLibrary,
    setEqualizerOpen,
    setDuplicatesOpen,
    setStorageOpen,
    setAppLockPin,
    disableAppLock,
    lockAppNow,
    openBatterySettingsGuide,
  } = useEdith();

  const [pinDraft, setPinDraft] = useState('');
  const [settingPin, setSettingPin] = useState(false);

  if (!settingsOpen) return null;

  const themes: { id: ThemeMode; label: string; swatch: string }[] = [
    { id: 'light', label: 'Light', swatch: 'bg-[#f6f8fb] border-slate-300 text-slate-900' },
    { id: 'dark', label: 'AMOLED Dark', swatch: 'bg-[#000000] border-amber-400/50 text-white' },
    { id: 'darkblue', label: 'Dark Blue', swatch: 'bg-[#06142e] border-sky-400/50 text-sky-100' },
  ];

  const startupSections: { id: TopZoneFilter; label: string }[] = [
    { id: 'all', label: 'All List' },
    { id: 'recent', label: 'Recent Files' },
    { id: 'favorites', label: 'Favourites' },
    { id: 'continue', label: 'Continue Watching' },
    { id: 'playlists', label: 'Playlist' },
    { id: 'protected', label: 'Protected' },
  ];

  return (
    <div
      className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-end sm:items-center justify-center"
      onClick={() => setSettingsOpen(false)}
    >
      <div
        className="w-full max-w-lg max-h-[88vh] overflow-y-auto rounded-t-3xl sm:rounded-3xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-[var(--border-subtle)] p-5 space-y-5"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between">
          <div>
            <h2 className="font-display text-lg font-bold">Settings</h2>
            <p className="text-xs text-[var(--text-muted)]">100% Offline Gallery, Player & File Manager</p>
          </div>
          <button
            type="button"
            onClick={() => setSettingsOpen(false)}
            aria-label="Close settings"
            className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center hover:bg-[var(--bg-elevated)]"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Appearance Theme */}
        <div>
          <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Appearance Theme</p>
          <div className="grid grid-cols-3 gap-2">
            {themes.map((t) => (
              <button
                key={t.id}
                type="button"
                onClick={() => updateSettings({ theme: t.id })}
                className={`py-2.5 px-2.5 rounded-xl border text-xs font-bold transition-all ${t.swatch} ${
                  settings.theme === t.id ? 'ring-2 ring-[var(--accent-primary)] scale-[1.02]' : 'opacity-80'
                }`}
              >
                {t.label}
              </button>
            ))}
          </div>
        </div>

        {/* Grid Columns (2–6) & Folder Tile Preview Style */}
        <div className="space-y-3">
          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Grid Columns (2–6)</p>
            <div className="grid grid-cols-5 gap-2">
              {([2, 3, 4, 5, 6] as const).map((cols) => (
                <button
                  key={cols}
                  type="button"
                  onClick={() => updateSettings({ gridColumns: cols })}
                  className={`py-2 rounded-xl text-xs font-mono-num font-bold ${
                    settings.gridColumns === cols
                      ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                      : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                  }`}
                >
                  {cols} Cols
                </button>
              ))}
            </div>
          </div>

          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Folder Tile Preview</p>
            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                onClick={() => updateSettings({ tilePreviewStyle: 'single' })}
                className={`py-2 px-3 rounded-xl text-xs font-semibold ${
                  settings.tilePreviewStyle === 'single'
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                Single Cover
              </button>
              <button
                type="button"
                onClick={() => updateSettings({ tilePreviewStyle: 'collage2x2' })}
                className={`py-2 px-3 rounded-xl text-xs font-semibold ${
                  settings.tilePreviewStyle === 'collage2x2'
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                2×2 Collage (4 Previews)
              </button>
            </div>
          </div>
        </div>

        {/* Home Layout, Startup Section & Default Sort */}
        <div className="grid grid-cols-2 gap-3">
          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-1.5">Default Home Mode</p>
            <select
              value={settings.homeLayout}
              onChange={(e) => updateSettings({ homeLayout: e.target.value as HomeLayout })}
              className="w-full px-3 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs font-medium"
            >
              <option value="grid">Grid</option>
              <option value="list">List</option>
              <option value="filemanager">File Manager</option>
            </select>
          </div>
          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-1.5">Startup Top Section</p>
            <select
              value={settings.startupSection}
              onChange={(e) => {
                const sec = e.target.value as TopZoneFilter;
                updateSettings({ startupSection: sec });
                setTopZoneSection(sec);
              }}
              className="w-full px-3 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs font-medium"
            >
              {startupSections.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.label}
                </option>
              ))}
            </select>
          </div>
        </div>

        <div>
          <p className="text-xs font-semibold text-[var(--text-muted)] mb-1.5">Default Folder File Sort</p>
          <select
            value={settings.defaultSort}
            onChange={(e) => updateSettings({ defaultSort: e.target.value as SortOption })}
            className="w-full px-3 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs font-medium"
          >
            <option value="nameAsc">Name (1–9 / A–Z)</option>
            <option value="dateModifiedDesc">Modified (Newest)</option>
            <option value="dateModifiedAsc">Modified (Oldest)</option>
            <option value="sizeDesc">Largest First</option>
          </select>
        </div>

        {/* Lock-Screen / Background Media Filter */}
        <div>
          <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">
            Lock-Screen Background Media Filter
          </p>
          <div className="grid grid-cols-3 gap-2">
            {(
              [
                ['both', 'Audio & Video'],
                ['audio', 'Audio Only'],
                ['video', 'Video Only'],
              ] as [LockScreenMediaMode, string][]
            ).map(([mode, label]) => (
              <button
                key={mode}
                type="button"
                onClick={() => updateSettings({ lockScreenMediaMode: mode })}
                className={`py-2 px-2 rounded-xl text-xs font-semibold ${
                  settings.lockScreenMediaMode === mode
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {/* Secure App Lock */}
        <div className="p-3.5 rounded-2xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] space-y-2.5">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2">
              <Lock className="w-4 h-4 text-[var(--accent-primary)]" />
              <div>
                <p className="text-sm font-semibold">Secure App Lock</p>
                <p className="text-xs text-[var(--text-muted)]">
                  {settings.appLockEnabled ? 'PIN active on app launch' : 'Protect app launch with a PIN'}
                </p>
              </div>
            </div>
            {settings.appLockEnabled ? (
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => {
                    setSettingsOpen(false);
                    lockAppNow();
                  }}
                  className="px-2.5 py-1.5 rounded-lg bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold"
                >
                  Lock Now
                </button>
                <button
                  type="button"
                  onClick={disableAppLock}
                  className="px-2.5 py-1.5 rounded-lg bg-rose-500/20 text-rose-400 text-xs font-semibold"
                >
                  Disable
                </button>
              </div>
            ) : (
              <button
                type="button"
                onClick={() => setSettingPin((v) => !v)}
                className="px-3 py-1.5 rounded-lg bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold"
              >
                Enable
              </button>
            )}
          </div>

          {settingPin && !settings.appLockEnabled && (
            <form
              onSubmit={async (e) => {
                e.preventDefault();
                if (pinDraft.length < 4) return;
                await setAppLockPin(pinDraft);
                setPinDraft('');
                setSettingPin(false);
              }}
              className="flex gap-2 pt-1"
            >
              <input
                type="password"
                inputMode="numeric"
                value={pinDraft}
                onChange={(e) => setPinDraft(e.target.value.replace(/\D/g, ''))}
                placeholder="4+ digit App PIN"
                className="flex-1 px-3 py-2 rounded-xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] text-xs font-mono-num"
              />
              <button
                type="submit"
                className="px-3.5 py-2 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-xs font-semibold"
              >
                Save PIN
              </button>
            </form>
          )}
        </div>

        {/* Swipe Mode, Long-Press, Resume */}
        <div className="space-y-3">
          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Media Swipe Mode</p>
            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                onClick={() => updateSettings({ playerNavMode: 'vertical' })}
                className={`py-2 px-3 rounded-xl text-xs font-semibold ${
                  settings.playerNavMode === 'vertical'
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                Vertical Reels Scroll
              </button>
              <button
                type="button"
                onClick={() => updateSettings({ playerNavMode: 'horizontal' })}
                className={`py-2 px-3 rounded-xl text-xs font-semibold ${
                  settings.playerNavMode === 'horizontal'
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                Horizontal Left / Right
              </button>
            </div>
          </div>

          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Video Long-Press Action</p>
            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                onClick={() => updateSettings({ longPressMode: 'speed2x' })}
                className={`py-2 px-3 rounded-xl text-xs font-semibold ${
                  settings.longPressMode === 'speed2x'
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                Hold for 2.0x Speed
              </button>
              <button
                type="button"
                onClick={() => updateSettings({ longPressMode: 'quickpanel' })}
                className={`py-2 px-3 rounded-xl text-xs font-semibold ${
                  settings.longPressMode === 'quickpanel'
                    ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                    : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                }`}
              >
                Open Quick Panel
              </button>
            </div>
          </div>

          <div>
            <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Video Resume Behavior</p>
            <div className="grid grid-cols-3 gap-2">
              {(
                [
                  ['resume', 'Resume'],
                  ['restart', 'Start Over'],
                  ['ask', 'Ask First'],
                ] as const
              ).map(([mode, label]) => (
                <button
                  key={mode}
                  type="button"
                  onClick={() => updateSettings({ resumeBehavior: mode })}
                  className={`py-2 px-2 rounded-xl text-xs font-semibold ${
                    settings.resumeBehavior === mode
                      ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                      : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* High-Contrast Toggles */}
        <div className="space-y-3 pt-2 border-t border-[var(--border-subtle)]">
          <ToggleRow
            title="Show Top Zone Badges"
            subtitle="Display All List, Recent, Favourites, Continue, Playlist & Protected bar"
            checked={settings.showTopZone}
            onToggle={() => updateSettings({ showTopZone: !settings.showTopZone })}
          />
          <ToggleRow
            title="Show Filenames on Grid"
            subtitle="Display file title below thumbnails inside folders"
            checked={settings.showFilenames}
            onToggle={() => updateSettings({ showFilenames: !settings.showFilenames })}
          />
          <ToggleRow
            title="Compact List Rows"
            subtitle="Tighter padding for dense file browsing"
            checked={settings.compactGrid}
            onToggle={() => updateSettings({ compactGrid: !settings.compactGrid })}
          />
          <ToggleRow
            title="Show Hidden Folders"
            subtitle="Include hidden folders in Home grid and search"
            checked={settings.showHiddenFolders}
            onToggle={() => updateSettings({ showHiddenFolders: !settings.showHiddenFolders })}
          />
          <ToggleRow
            title="Auto-Play Next Media"
            subtitle="Advance queue automatically when playback ends"
            checked={settings.autoPlayNext}
            onToggle={() => updateSettings({ autoPlayNext: !settings.autoPlayNext })}
          />
          <ToggleRow
            title="Continue Video Audio While Locked"
            subtitle="Play video audio when screen locks (based on lock-screen filter)"
            checked={settings.continueVideoAudioLocked}
            onToggle={() =>
              updateSettings({ continueVideoAudioLocked: !settings.continueVideoAudioLocked })
            }
          />
          <ToggleRow
            title="Pause on Headphone Disconnect"
            subtitle="Automatically pause playback if headset unplugs"
            checked={settings.pauseOnHeadphoneDisconnect}
            onToggle={() =>
              updateSettings({ pauseOnHeadphoneDisconnect: !settings.pauseOnHeadphoneDisconnect })
            }
          />
          <ToggleRow
            title="Invisible Brightness Gesture"
            subtitle="Swipe invisible bar/edge in video player to adjust brightness"
            checked={settings.brightnessGestureEnabled}
            onToggle={() =>
              updateSettings({ brightnessGestureEnabled: !settings.brightnessGestureEnabled })
            }
          />
          <ToggleRow
            title="Invisible Volume Gesture"
            subtitle="Swipe invisible bar/edge in video player to adjust system volume"
            checked={settings.volumeGestureEnabled}
            onToggle={() =>
              updateSettings({ volumeGestureEnabled: !settings.volumeGestureEnabled })
            }
          />
          <ToggleRow
            title="Reduced Motion"
            subtitle="Minimize transition animations"
            checked={settings.reducedMotion}
            onToggle={() => updateSettings({ reducedMotion: !settings.reducedMotion })}
          />
        </div>

        {/* Hidden Folders */}
        {settings.hiddenFolders.length > 0 && (
          <div className="pt-2 border-t border-[var(--border-subtle)] space-y-2">
            <p className="text-xs font-semibold text-[var(--text-muted)]">Hidden Folders</p>
            {settings.hiddenFolders.map((fid) => (
              <div
                key={fid}
                className="flex items-center justify-between px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs"
              >
                <span className="truncate">{fid.replace(/^(sys|loc):/, '')}</span>
                <button
                  type="button"
                  onClick={() => toggleFolderHidden(fid)}
                  className="text-[var(--accent-primary)] font-semibold flex items-center gap-1"
                >
                  <Eye className="w-3.5 h-3.5" />
                  <span>Unhide</span>
                </button>
              </div>
            ))}
          </div>
        )}

        {/* ColorOS Battery + Utility Tools */}
        <div className="pt-2 border-t border-[var(--border-subtle)] space-y-2">
          <button
            type="button"
            onClick={openBatterySettingsGuide}
            className="w-full px-3.5 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center justify-between"
          >
            <span className="flex items-center gap-2">
              <BatteryCharging className="w-4 h-4 text-emerald-400" />
              <span>Background Playback Battery Settings</span>
            </span>
          </button>

          <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
            <button
              type="button"
              onClick={() => {
                setSettingsOpen(false);
                setStorageOpen(true);
              }}
              className="px-3 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center justify-center gap-1.5"
            >
              <HardDrive className="w-4 h-4 text-emerald-400" />
              <span>Storage</span>
            </button>
            <button
              type="button"
              onClick={() => {
                setSettingsOpen(false);
                setDuplicatesOpen(true);
              }}
              className="px-3 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center justify-center gap-1.5"
            >
              <Copy className="w-4 h-4 text-violet-400" />
              <span>Duplicates</span>
            </button>
            <button
              type="button"
              onClick={() => {
                setSettingsOpen(false);
                setEqualizerOpen(true);
              }}
              className="px-3 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center justify-center gap-1.5"
            >
              <Sliders className="w-4 h-4 text-blue-400" />
              <span>5-Band EQ</span>
            </button>
            <button
              type="button"
              onClick={seedTestLibrary}
              className="px-3 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center justify-center gap-1.5"
            >
              <Sparkles className="w-4 h-4 text-amber-400" />
              <span>Add Sample Files</span>
            </button>
            <button
              type="button"
              onClick={clearCache}
              className="px-3 py-2.5 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center justify-center gap-1.5 text-rose-400 col-span-2 sm:col-span-1"
            >
              <Trash2 className="w-4 h-4" />
              <span>Clear Cache</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
