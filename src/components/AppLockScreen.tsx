import React, { useState } from 'react';
import { Lock } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { ShieldIcon } from './ShieldIcon';

export const AppLockScreen: React.FC = () => {
  const { appLocked, verifyAppLockPin } = useEdith();
  const [pin, setPin] = useState('');
  const [error, setError] = useState('');

  if (!appLocked) return null;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const ok = await verifyAppLockPin(pin);
    if (!ok) {
      setError('Incorrect App Lock PIN');
      setPin('');
    } else {
      setError('');
      setPin('');
    }
  };

  return (
    <div className="fixed inset-0 z-[100] bg-[var(--bg-canvas)] text-[var(--text-primary)] flex items-center justify-center p-6">
      <div className="w-full max-w-sm rounded-3xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] p-6 text-center space-y-5 shadow-2xl">
        <div className="flex flex-col items-center gap-2">
          <ShieldIcon size={48} />
          <h1 className="font-display text-2xl font-bold tracking-tight">App Locked</h1>
          <p className="text-xs text-[var(--text-muted)]">
            Enter your PIN to continue
          </p>
        </div>

        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="relative">
            <Lock className="w-4 h-4 text-[var(--text-muted)] absolute left-3.5 top-1/2 -translate-y-1/2" />
            <input
              type="password"
              inputMode="numeric"
              autoFocus
              value={pin}
              onChange={(e) => setPin(e.target.value.replace(/\D/g, ''))}
              placeholder="Enter PIN"
              className="w-full pl-10 pr-4 py-3 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-center text-lg font-mono-num tracking-widest"
            />
          </div>
          {error && <p className="text-xs text-rose-400 font-medium">{error}</p>}
          <button
            type="submit"
            className="w-full py-3 rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] text-sm font-semibold"
          >
            Unlock
          </button>
        </form>
      </div>
    </div>
  );
};
