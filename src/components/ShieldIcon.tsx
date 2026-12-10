import React from 'react';

interface ShieldIconProps {
  className?: string;
  size?: number;
}

/**
 * Captain America round vibranium shield emblem for Doom.
 */
export const ShieldIcon: React.FC<ShieldIconProps> = ({ className = '', size = 32 }) => {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 64 64"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      aria-hidden="true"
    >
      {/* Outer Red Ring */}
      <circle cx="32" cy="32" r="30" fill="#DC2626" />
      {/* Silver/White Ring */}
      <circle cx="32" cy="32" r="23" fill="#F8FAFC" />
      {/* Inner Red Ring */}
      <circle cx="32" cy="32" r="16.5" fill="#DC2626" />
      {/* Center Blue Field */}
      <circle cx="32" cy="32" r="10" fill="#1D4ED8" />
      {/* Centered 5-Point White Star */}
      <path
        d="M32 23.2L34.35 28.6L40.2 29.1L35.75 32.95L37.05 38.7L32 35.65L26.95 38.7L28.25 32.95L23.8 29.1L29.65 28.6L32 23.2Z"
        fill="#FFFFFF"
      />
    </svg>
  );
};
