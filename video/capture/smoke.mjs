import { startCapture, APP } from './lib.mjs';

const cap = await startCapture('smoke');
await cap.goto(APP);
cap.mark('home', '홈');
await cap.moveTo({ x: 700, y: 400 });
await cap.scroll(600);
cap.mark('scrolled', '스크롤');
await cap.click(cap.page.getByRole('button', { name: '로그인' }).first());
await cap.pause(1000);
console.log(await cap.shot('login'));
await cap.finish();
