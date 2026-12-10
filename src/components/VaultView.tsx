import React, { useMemo, useState } from 'react';
import { Lock, RotateCcw, ShieldCheck, Trash2, Unlock } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { MediaTile } from './MediaTile';

export const VaultView: React.FC = () => {
  const {
    items,
    settings,
    nativeAndroid,
    vaultUnlocked,
    setVaultPin,
    verifyVaultPin,
    lockVault,
    openMediaInPlayer,
    selectedIds,
    isSelecting,
    toggleSelectId,
    restoreFromVault,
    moveToTrash,
  } = useEdith();

  const [pinInput, setPinInput] = useState('');
  const [confirmPinInput, setConfirmPinInput] = useState('');
  const [errorMsg, setErrorMsg] = useState('');

  const vaultedItems = useMemo(
    () => items.filter((m) => m.isVaulted && !m.isTrashed),
    [items]
  );

  const hasPin = Boolean(settings.pinHash && settings.pinSalt);

  const handleSetPin = async (e: React.FormEvent) => {
    e.preventDefault();
    if (pinInput.length !== 6) {
      setErrorMsg('Please enter an exact 6-digit PIN');
      return;
    }
    if (pinInput !== confirmPinInput) {
      setErrorMsg('PINs do not match');
      return;
    }
    setErrorMsg('');
    await setVaultPin(pinInput);
    setPinInput('');
    setConfirmPinInput('');
  };

  const handleUnlock = async (e: React.FormEvent) => {
    e.preventDefault();
    if (pinInput.length < 4) {
      setErrorMsg('Enter your 6-digit PIN');
      return;
    }
    const res = await verifyVaultPin(pinInput);
    if (!res.ok) {
      setErrorMsg(
        res.waitSeconds
          ? `Too many attempts. Wait ${res.waitSeconds}s`
          : 'Incorrect PIN'
      );
    } else {
      setErrorMsg('');
      setPinInput('');
    }
  };

  const gridClass =
    settings.gridColumns === 2
      ? 'grid-cols-2'
      : settings.gridColumns === 3
      ? 'grid-cols-3'
      : settings.gridColumns === 5
      ? 'grid-cols-5'
      : settings.gridColumns === 6
      ? 'grid-cols-6'
      : 'grid-cols-4';

  if (!vaultUnlocked) {
    return (
      <div className="min-h-[65vh] px-4 flex items-center justify-center pb-16">
        <div className="w-full max-w-sm rounded-3xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] p-6 text-center space-y-4">
          <div className="w-12 h-12 rounded-2xl bg-[var(--accent-primary)]/15 text-[var(--accent-primary)] mx-auto flex items-center justify-center">
            <Lock className="w-6 h-6" />
          </div>
          <div>
            <h1 className="font-display text-xl font-bold text-[var(--text-primary)]">
              {hasPin ? 'Unlock Private Safe' : 'Create 6-Digit Safe PIN'}
            </h1>
            <p className="text-xs text-[var(--text-muted)] mt-1">
              {hasPin
                ? 'Enter your 6-digit PIN to open protected files'
                : 'Protect private photos, videos, audio & documents with a 6-digit PIN'}
            </p>
            <p className="text-[11px] text-[var(--text-muted)] mt-1">
              {nativeAndroid
                ? 'Hardware Keystore AES-GCM · Auto-locks on background'
                : 'SHA-256 salted lock · Auto-locks on background'}
            </p>
          </div>

          <form onSubmit={hasPin ? handleUnlock : handleSetPin} className="space-y-3">
            <input
              type="password"
              inputMode="numeric"
              maxLength={6}
              value={pinInput}
              onChange={(e) => setPinInput(e.target.value.replace(/\D/g, '').slice(0, 6))}
              placeholder="6-digit PIN"
              className="w-full px-4 py-3 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-center text-lg font-mono-num tracking-[0.4em] text-[var(--text-primary)]"
            />
            {!hasPin && (
              <input
                type="password"
                inputMode="numeric"
                maxLength={6}
                value={confirmPinInput}
                onChange={(e) => setConfirmPinInput(e.target.value.replace(/\D/g, '').slice(0, 6))}
                placeholder="Confirm 6-digit PIN"
                className="w-full px-4 py-3 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-center text-lg font-mono-num tracking-[0.4em] text-[var(--text-primary)]"
              />
            )}
            {errorMsg && <p className="text-xs text-rose-400 font-medium">{errorMsg}</p>}
            <button
              type="submit"
              className="w-full py-3 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-sm font-semibold flex items-center justify-center gap-2"
            >
              <ShieldCheck className="w-4 h-4" />
              <span>{hasPin ? 'Unlock Safe' : 'Save 6-PIN & Open'}</span>
            </button>
          </form>
        </div>
      </div>
    );
  }

  return (
    <div className="pb-20">
      <div className="px-4 py-2.5 border-b border-[var(--border-subtle)] flex items-center justify-between">
        <p className="text-sm font-bold text-[var(--text-primary)]">
          Protected Files ({vaultedItems.length})
        </p>
        <button
          type="button"
          onClick={lockVault}
          className="px-3 py-1.5 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs font-semibold text-[var(--text-primary)] flex items-center gap-1.5"
        >
          <Unlock className="w-3.5 h-3.5" />
          <span>Lock</span>
        </button>
      </div>

      {vaultedItems.length === 0 ? (
        <div className="py-16 px-4 text-center text-sm text-[var(--text-muted)]">
          Private Safe is empty. Select files in any folder or viewer and move them to Safe.
        </div>
      ) : settings.homeLayout === 'list' ? (
        <div className="p-3 space-y-2">
          {vaultedItems.map((item) => (
            <MediaTile
              key={item.id}
              item={item}
              variant="list"
              isSelecting={isSelecting}
              isSelected={selectedIds.includes(item.id)}
              onOpen={(it) => openMediaInPlayer(it, vaultedItems)}
              onToggleSelect={toggleSelectId}
              onStartDragSelect={(id) => toggleSelectId(id)}
            />
          ))}
        </div>
      ) : (
        <div className={`p-1.5 grid ${gridClass} gap-0.5`}>
          {vaultedItems.map((item) => (
            <MediaTile
              key={item.id}
              item={item}
              sharpCorners
              isSelecting={isSelecting}
              isSelected={selectedIds.includes(item.id)}
              onOpen={(it) => openMediaInPlayer(it, vaultedItems)}
              onToggleSelect={toggleSelectId}
              onStartDragSelect={(id) => toggleSelectId(id)}
            />
          ))}
        </div>
      )}

      {isSelecting && (
        <div className="fixed bottom-3 left-3 right-3 z-40 p-2.5 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl flex items-center justify-around">
          <button
            type="button"
            onClick={() => restoreFromVault(selectedIds)}
            className="px-4 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold flex items-center gap-1.5"
          >
            <RotateCcw className="w-4 h-4" />
            <span>Unhide ({selectedIds.length})</span>
          </button>
          <button
            type="button"
            onClick={() => moveToTrash(selectedIds)}
            className="px-4 py-2 rounded-xl bg-rose-600 text-white text-xs font-semibold flex items-center gap-1.5"
          >
            <Trash2 className="w-4 h-4" />
            <span>Delete</span>
          </button>
        </div>
      )}
    </div>
  );
};
