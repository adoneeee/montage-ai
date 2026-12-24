/** Lets the store grab a preview thumbnail from the engine without importing it (avoids a cycle). */
type ThumbFn = (width: number, height: number) => string | null;

let thumbFn: ThumbFn | null = null;

export const setThumbnailer = (fn: ThumbFn | null): void => {
  thumbFn = fn;
};

export const getThumbnail = (width = 320, height = 180): string | undefined => {
  try {
    return thumbFn?.(width, height) ?? undefined;
  } catch {
    return undefined;
  }
};
