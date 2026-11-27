// [N-04] React 메일 템플릿(src/mail)을 정적 HTML로 바꿔 Spring 리소스(src/main/resources)에 저장한다.
// 실행: npm run build:mail  (결과 HTML은 커밋한다. IDE에서 Spring만 실행해도 메일 템플릿이 있어야 하므로)
import { mkdir, writeFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import react from '@vitejs/plugin-react';
import { createServer } from 'vite';

const frontendRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const resourcesRoot = resolve(frontendRoot, '../src/main/resources');

const server = await createServer({
  root: frontendRoot,
  configFile: false,
  plugins: [react()],
  appType: 'custom',
  server: { middlewareMode: true, hmr: false },
  logLevel: 'warn',
});

try {
  const { renderMailTemplates } = await server.ssrLoadModule('/src/mail/templates.tsx');
  for (const { name, html } of renderMailTemplates()) {
    const file = resolve(resourcesRoot, `${name}.html`);
    await mkdir(dirname(file), { recursive: true });
    await writeFile(file, html, 'utf8');
    console.log(`메일 템플릿 생성: ${file}`);
  }
} finally {
  await server.close();
}
