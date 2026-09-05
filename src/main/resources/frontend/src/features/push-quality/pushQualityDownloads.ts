export const savePushDownload = (
  blob: Blob,
  filename: string,
): void => {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  anchor.hidden = true;
  document.body.appendChild(anchor);
  try {
    anchor.click();
  } finally {
    anchor.remove();
    // Let the browser consume the object URL before it is released. Revoking
    // it synchronously makes blob downloads timing-dependent and can cancel
    // them in embedded browser runtimes.
    window.setTimeout(() => URL.revokeObjectURL(url), 0);
  }
};

/**
 * Starts a same-origin download while the initiating user gesture is active.
 *
 * Large exports must not be fetched into a Blob before the download starts:
 * embedded browser runtimes can drop the trusted user activation while the
 * response is being generated and then ignore the delayed synthetic click.
 */
export const startPushUrlDownload = (url: string): void => {
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = '';
  anchor.hidden = true;
  document.body.appendChild(anchor);
  try {
    anchor.click();
  } finally {
    anchor.remove();
  }
};
