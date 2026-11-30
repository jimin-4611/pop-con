import { ApiError, apiUpload } from './http';

/** [공통] 이미지 업로드. 서버 Policy.UPLOAD_IMAGE_MAX_BYTES와 같은 값 */
export const UPLOAD_IMAGE_MAX_BYTES = 5 * 1024 * 1024;
export const UPLOAD_IMAGE_ACCEPT = 'image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp';

const ALLOWED_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp']);
const ALLOWED_EXTENSIONS = /\.(jpe?g|png|webp)$/i;
// 서버 UploadedImage 주소 모양과 같다
const UPLOADED_PATH = /^\/uploads\/images\/\d{4}\/(0[1-9]|1[0-2])\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(jpg|png|webp)$/;

export async function uploadImage(file: File): Promise<string> {
  const form = new FormData();
  form.append('image', file);
  const { url } = await apiUpload<{ url: string }>('/api/uploads/images', form);
  return url;
}

/** 서버 ImageUrls.isAllowed와 같은 규칙: 외부 http(s) 주소 또는 직접 올린 이미지 경로 */
export function isAllowedImageUrl(url: string): boolean {
  if (UPLOADED_PATH.test(url)) return true;
  if (/[\s\u0000-\u001f\u007f]/.test(url)) return false;
  try {
    const parsed = new URL(url);
    return (parsed.protocol === 'http:' || parsed.protocol === 'https:') && parsed.hostname !== '';
  } catch {
    return false;
  }
}

/** 올리기 전에 브라우저에서 먼저 거른다. 최종 판단은 서버가 파일 내용으로 한다 */
export function imageFileProblem(file: File): string | null {
  // 일부 운영체제는 webp 등의 type을 비워 보내서 확장자로도 본다
  const typeOk = file.type ? ALLOWED_TYPES.has(file.type) : ALLOWED_EXTENSIONS.test(file.name);
  if (!typeOk || file.size === 0) return 'JPG, PNG, WEBP 이미지 파일만 올릴 수 있어요.';
  if (file.size > UPLOAD_IMAGE_MAX_BYTES) return `이미지는 ${UPLOAD_IMAGE_MAX_BYTES / (1024 * 1024)}MB까지 올릴 수 있어요.`;
  return null;
}

export function uploadErrorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  return '네트워크 문제로 이미지를 올리지 못했어요. 연결을 확인하고 다시 시도해 주세요.';
}
