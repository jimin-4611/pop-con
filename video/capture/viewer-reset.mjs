import { execFileSync } from 'node:child_process';
import path from 'node:path';

const DOCKER = process.platform === 'win32'
  ? path.join(process.env.LOCALAPPDATA ?? '', 'Programs', 'DockerDesktop', 'resources', 'bin', 'docker.exe')
  : 'docker';

const BUYER = "(SELECT member_id FROM member WHERE login_id = 'demo_buyer')";

const SQL = `
SET @m := ${BUYER};
UPDATE event e JOIN wishlist w ON w.event_id = e.event_id AND w.member_id = @m SET e.wish_count = GREATEST(e.wish_count - 1, 0);
DELETE FROM wishlist WHERE member_id = @m;
DELETE p FROM taste_tournament_pick p JOIN taste_tournament t ON t.tournament_id = p.tournament_id WHERE t.member_id = @m;
DELETE en FROM taste_tournament_entry en JOIN taste_tournament t ON t.tournament_id = en.tournament_id WHERE t.member_id = @m;
DELETE FROM taste_tournament WHERE member_id = @m;
DELETE FROM member_taste WHERE member_id = @m;
DELETE FROM member_search_history WHERE member_id = @m;
`;

/** 로컬 팀 개발 DB에서 demo_buyer의 찜·취향 월드컵·검색 기록을 지워 녹화를 처음 상태로 되돌린다. */
export function resetBuyer() {
  execFileSync(
    DOCKER,
    ['exec', '-i', '-e', 'MYSQL_PWD=popcon-dev-db', 'popcon-team-dev-mysql-1',
      'mysql', '-upopcon_dev', 'popcon_dev', '--default-character-set=utf8mb4'],
    { input: SQL, stdio: ['pipe', 'inherit', 'inherit'] },
  );
}
