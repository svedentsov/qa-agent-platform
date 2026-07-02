import styles from '../AIAgentTestingPage.module.css';

export function statusClass(status?: string | null): string {
  const normalized = (status || '').toUpperCase();
  if (['PASSED', 'PASS', 'SUCCESS', 'READY', 'COMPLETED'].includes(normalized)) {
    return styles.statusPassed;
  }
  if (['FAILED', 'FAIL', 'FAILURE', 'CANCELLED'].includes(normalized)) {
    return styles.statusFailed;
  }
  if (['RUNNING', 'QUEUED', 'IN_PROGRESS'].includes(normalized)) {
    return styles.statusRunning;
  }
  return styles.statusNeutral;
}

export function categoryTone(category?: string | null): string {
  const normalized = (category || '').toUpperCase();
  if (normalized.includes('SECURITY') || normalized.includes('COMPLIANCE')) {
    return styles.toneRed;
  }
  if (normalized.includes('TEST') || normalized.includes('TMS') || normalized.includes('QUALITY')) {
    return styles.toneGreen;
  }
  if (normalized.includes('DATA') || normalized.includes('KNOWLEDGE')) {
    return styles.toneCyan;
  }
  if (normalized.includes('CODE') || normalized.includes('ARCHITECTURE')) {
    return styles.toneAmber;
  }
  return styles.toneBlue;
}