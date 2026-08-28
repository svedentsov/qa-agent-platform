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
