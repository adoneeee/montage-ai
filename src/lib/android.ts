/**
 * جسر التطبيق الأصلي (Android WebView).
 * عند فتح التطبيق داخل غلاف Android يوفّر الغلاف كائن window.AndroidApp
 * لحفظ الملفات المصدَّرة في مجلد «التنزيلات» على الجهاز.
 */

export interface AndroidBridge {
  beginSave(name: string, mime: string): void;
  writeChunk(base64: string): void;
  finishSave(): void;
  cancelSave(): void;
}

declare global {
  interface Window {
    AndroidApp?: AndroidBridge;
    __androidSaved?: (ok: boolean, message: string) => void;
    __androidBack?: () => boolean;
    __androidPause?: () => void;
  }
}

export const isAndroidApp = (): boolean =>
  typeof window !== 'undefined' && typeof window.AndroidApp === 'object' && window.AndroidApp !== null;

const CHUNK_BYTES = 384 * 1024;

const bytesToBase64 = (bytes: Uint8Array): string => {
  let binary = '';
  const step = 0x8000;
  for (let i = 0; i < bytes.length; i += step) {
    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + step) as unknown as number[]);
  }
  return btoa(binary);
};

/**
 * يرسل الملف إلى الغلاف الأصلي على شكل أجزاء Base64 (لتفادي حدود الذاكرة مع الفيديوهات الكبيرة)
 * ثم ينتظر رد الغلاف عبر window.__androidSaved.
 */
export const saveBlobToAndroid = (blob: Blob, filename: string): Promise<{ ok: boolean; message: string }> =>
  new Promise((resolve) => {
    const bridge = window.AndroidApp;
    if (!bridge) {
      resolve({ ok: false, message: 'الحفظ على الجهاز غير متاح في هذا الإصدار.' });
      return;
    }
    let settled = false;
    const finish = (ok: boolean, message: string) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      window.__androidSaved = undefined;
      resolve({ ok, message });
    };
    const timer = window.setTimeout(() => finish(false, 'انتهت مهلة الحفظ على الجهاز. جرّب تصديراً أقصر.'), 180000);
    window.__androidSaved = (ok, message) => finish(ok, message);
    void (async () => {
      try {
        const buffer = new Uint8Array(await blob.arrayBuffer());
        bridge.beginSave(filename, blob.type || 'application/octet-stream');
        for (let offset = 0; offset < buffer.length; offset += CHUNK_BYTES) {
          bridge.writeChunk(bytesToBase64(buffer.subarray(offset, Math.min(buffer.length, offset + CHUNK_BYTES))));
        }
        bridge.finishSave();
      } catch {
        try {
          bridge.cancelSave();
        } catch {
          /* ignore */
        }
        finish(false, 'تعذّر تجهيز الملف للحفظ على الجهاز.');
      }
    })();
  });
