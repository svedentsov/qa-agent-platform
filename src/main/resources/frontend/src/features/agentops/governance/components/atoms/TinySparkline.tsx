import React from 'react';

interface TinySparklineProps {
  seed?: number;
  tone?: 'blue' | 'green' | 'orange' | 'red';
}

const COLORS = {
  blue: '#2563eb',
  green: '#16a34a',
  orange: '#f59e0b',
  red: '#ef4444',
};

export const TinySparkline: React.FC<TinySparklineProps> = ({ seed = 42, tone = 'blue' }) => {
  const points = Array.from({ length: 9 }, (_, index) => {
    const value = 16 + ((seed * (index + 3) + index * 11) % 28);
    return `${index * 12},${48 - value}`;
  }).join(' ');

  return (
    <svg width="108" height="38" viewBox="0 0 108 38" role="img" aria-label="trend">
      <polyline points={points} fill="none" stroke={COLORS[tone]} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
};

