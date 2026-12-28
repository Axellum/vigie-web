/** Whether the browser can show a scene: it unzips the file of the place itself. */
export const canShow = () =>
	typeof DecompressionStream === 'function' && typeof OffscreenCanvas === 'function';
