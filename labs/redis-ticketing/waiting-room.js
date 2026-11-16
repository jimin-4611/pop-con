import { randomUUID } from 'node:crypto';

const prefix = 'study:ticket:waiting-room';
const queueKey = `${prefix}:queue`;
const sequenceKey = `${prefix}:seq`;
const admissionIntervalSeconds = 8;
const admissionTtlSeconds = 90;
const entryKey = actor => `${prefix}:entry:${actor}`;

const joinScript = `
if redis.call('EXISTS', KEYS[3]) == 0 and not redis.call('ZSCORE', KEYS[1], ARGV[1]) then
    local sequence = redis.call('INCR', KEYS[2])
    redis.call('ZADD', KEYS[1], 'NX', sequence, ARGV[1])
end
return 1
`;

const statusScript = `
local ttl = redis.call('TTL', KEYS[2])
if ttl >= 0 then return {'admitted', ttl} end
local rank = redis.call('ZRANK', KEYS[1], ARGV[1])
if rank then return {'waiting', rank} end
return {'idle', 0}
`;

const admitScript = `
local first = redis.call('ZRANGE', KEYS[1], 0, 0)[1]
if first ~= ARGV[1] then return 0 end
redis.call('SET', KEYS[2], ARGV[2], 'EX', ARGV[3])
redis.call('ZPOPMIN', KEYS[1])
return 1
`;

export function createWaitingRoom(redis) {
  let timer;

  async function status(actor) {
    const [state, value] = await redis.eval(statusScript, {
      keys: [queueKey, entryKey(actor)],
      arguments: [actor],
    });
    return {
      state,
      ahead: state === 'waiting' ? value : null,
      ttl: state === 'admitted' ? value : null,
      admissionIntervalSeconds,
    };
  }

  function scheduleAdmission() {
    if (timer) return;
    timer = setTimeout(admitNext, admissionIntervalSeconds * 1000);
  }

  async function admitNext() {
    timer = undefined;
    try {
      const [actor] = await redis.zRange(queueKey, 0, 0);
      if (!actor) return;
      await redis.eval(admitScript, {
        keys: [queueKey, entryKey(actor)],
        arguments: [actor, randomUUID(), String(admissionTtlSeconds)],
      });
      scheduleAdmission();
    } catch (error) {
      console.error('대기실 입장 처리:', error.message);
      if (redis.isReady) scheduleAdmission();
    }
  }

  async function join(actor) {
    await redis.eval(joinScript, {
      keys: [queueKey, sequenceKey, entryKey(actor)],
      arguments: [actor],
    });
    scheduleAdmission();
    return status(actor);
  }

  async function resume() {
    if (await redis.zCard(queueKey)) scheduleAdmission();
  }

  return { join, status, resume };
}
