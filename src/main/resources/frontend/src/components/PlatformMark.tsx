import type { SVGProps } from 'react';

export type PlatformMarkProps = SVGProps<SVGSVGElement> & {
  size?: number | string;
};

export const PlatformMark = ({ size = 24, ...props }: PlatformMarkProps) => (
  <svg
    width={size}
    height={size}
    {...props}
    viewBox="0 0 36 36"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    aria-hidden="true"
    focusable="false"
    data-platform-mark="true"
  >
    <circle
      cx="18"
      cy="18"
      r="11.5"
      data-ring="outer"
      stroke="currentColor"
      strokeWidth="2.2"
    />
    <path
      d="M18 2V7.5M18 28.5V34M2 18H7.5M28.5 18H34"
      data-crosshair="true"
      stroke="currentColor"
      strokeWidth="2.2"
      strokeLinecap="round"
    />
    <circle cx="18" cy="18" r="2.5" data-center="true" fill="currentColor" />
  </svg>
);
