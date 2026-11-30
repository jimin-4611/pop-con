import { loadFont } from '@remotion/fonts';
import { staticFile } from 'remotion';

// 구글 폰트 CDN은 한글 조각 파일이 많아 렌더 중 끊기므로, 폰트 파일을 public/fonts에 두고 직접 읽는다
loadFont({ family: 'BlackHanSans', url: staticFile('fonts/BlackHanSans.ttf') });
loadFont({ family: 'Jua', url: staticFile('fonts/Jua.ttf') });
loadFont({ family: 'Pretendard', url: staticFile('fonts/PretendardVariable.woff2'), weight: '100 900' });

export const FONT_HEAD = 'BlackHanSans';
export const FONT_CUTE = 'Jua';
export const FONT_BODY = 'Pretendard';

export const C = {
  cream: '#FFF6DC',
  paper: '#FFFDF5',
  ink: '#1C1917',
  yellow: '#FFD43B',
  butter: '#FEF08A',
  red: '#FF4D4D',
  rose: '#F43F5E',
  pink: '#FFB3C7',
  sky: '#4CC9F0',
  blue: '#3A86FF',
  mint: '#3DDC97',
  purple: '#9B5DE5',
  orange: '#FF9F1C',
  gray: '#D6D3D1',
};

export const FPS = 30;
export const W = 1920;
export const H = 1080;
