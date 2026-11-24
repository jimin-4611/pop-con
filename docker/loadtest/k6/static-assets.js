// [T-18] 첫 화면 정적 파일 부하: 브라우저처럼 index.html을 받고, 그 안의 js·css를 받는다.
// NGINX 정적 캐시·압축 전후 비교용. Spring까지 간 요청 수(spring_hits)와 받은 바이트를 센다.
//   k6 run -e LABEL=before docker/loadtest/k6/static-assets.js
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://127.0.0.1:8090';
const springHits = new Counter('spring_hits');
const cacheHits = new Counter('nginx_cache_hits');
const staticHits = new Counter('nginx_static_hits');

export const options = {
  scenarios: {
    page_load: {
      executor: 'shared-iterations',
      vus: Number(__ENV.VUS || 100),
      iterations: Number(__ENV.ITERATIONS || 3000),
      maxDuration: '10m',
    },
  },
  tags: { label: __ENV.LABEL || 'run' },
};

// 브라우저와 같이 압축된 응답을 받겠다고 알린다 (k6가 자동으로 풀어서 본다)
const params = (api) => ({ headers: { 'Accept-Encoding': 'gzip, deflate, br' }, tags: { api } });

function count(res) {
  if (res.headers['X-Upstream']) springHits.add(1);
  if (res.headers['X-Cache-Status'] === 'HIT') cacheHits.add(1);
  if (res.headers['X-Popcon-Static'] === 'nginx') staticHits.add(1);
}

export function setup() {
  const html = http.get(`${BASE}/popspot/index.html`).body;
  const assets = [...html.matchAll(/(?:src|href)="(\/popspot\/assets\/[^"]+)"/g)].map((m) => m[1]);
  if (assets.length === 0) throw new Error('index.html에서 js·css를 찾지 못했습니다');
  return { assets };
}

export default function (data) {
  const page = http.get(`${BASE}/popspot/index.html`, params('index'));
  count(page);
  check(page, { 'index 200': (r) => r.status === 200 });
  // 브라우저는 js·css를 동시에 받는다
  const responses = http.batch(data.assets.map((path) => ['GET', BASE + path, null, params(path.endsWith('.css') ? 'css' : 'js')]));
  responses.forEach((r) => {
    count(r);
    check(r, { 'asset 200': (x) => x.status === 200 });
  });
}
