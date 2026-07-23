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
      r="12.5"
      data-ring="outer"
      data-segments="5"
      stroke="currentColor"
      strokeWidth="1.4"
      strokeDasharray="13.82 1.89"
      transform="rotate(-90 18 18)"
    />
    <circle
      cx="18"
      cy="18"
      r="6.25"
      data-ring="inner"
      data-segments="3"
      stroke="currentColor"
      strokeWidth="1.4"
      strokeDasharray="11.52 1.57"
      transform="rotate(-90 18 18)"
    />
    <path
      d="M18 1.5V8.5M18 27.5V34.5M1.5 18H8.5M27.5 18H34.5"
      stroke="currentColor"
      strokeWidth="1.4"
    />
    <circle cx="18" cy="18" r="2.15" fill="currentColor" />
  </svg>
);
