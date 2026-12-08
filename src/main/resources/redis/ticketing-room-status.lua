-- [T-18] KEYS: queue, heartbeat, admissions, room state. Join and status use the same snapshot.
local member = ARGV[1]
local now = tonumber(ARGV[2])
local joining = ARGV[3] == 'join'
local closesAt = tonumber(ARGV[4])
local retention = tonumber(ARGV[5])
local heartbeatTimeout = tonumber(ARGV[6])
local graceMillis = tonumber(ARGV[7])

if joining then
    if now >= closesAt then return {'CLOSED'} end
    redis.call('HSET', KEYS[4], 'closesAt', closesAt)
    redis.call('PEXPIREAT', KEYS[4], closesAt + retention)
else
    closesAt = tonumber(redis.call('HGET', KEYS[4], 'closesAt'))
    if not closesAt then return {'IDLE'} end
    if now >= closesAt then return {'CLOSED'} end
end

local untilAt = tonumber(redis.call('ZSCORE', KEYS[3], member))
if untilAt and now < untilAt then return {'ADMITTED'} end

local fields = redis.call('HMGET', KEYS[4], 'initialAdmitted', 'nextAt', 'recoveryUntil', 'redisRunId')
local recoveryUntil = tonumber(fields[3]) or 0
local lastSeen = tonumber(redis.call('ZSCORE', KEYS[2], member))
local stale = lastSeen and lastSeen <= now - heartbeatTimeout
if joining or stale then
    -- Detect a Redis restart before this member joins the queue: otherwise the joiner alone
    -- looks like a restored queue and admission pauses for the whole grace period.
    recoveryUntil = waitingRoomRecoveryUntil(KEYS[1], KEYS[4], now, graceMillis)
end
if stale and now >= recoveryUntil then
    redis.call('ZREM', KEYS[1], member)
    redis.call('ZREM', KEYS[2], member)
end

local rank = redis.call('ZRANK', KEYS[1], member)
if not rank then
    if not joining then return {'IDLE'} end
    local score = redis.call('HINCRBY', KEYS[4], 'seq', 1)
    redis.call('ZADD', KEYS[1], 'NX', score, member)
    rank = redis.call('ZRANK', KEYS[1], member)
end

redis.call('ZADD', KEYS[2], now, member)
redis.call('PEXPIREAT', KEYS[1], closesAt + retention)
redis.call('PEXPIREAT', KEYS[2], closesAt + retention)
local admitted = tonumber(fields[1]) or 0
local nextAt = tonumber(fields[2]) or 0
return {'WAITING', rank, admitted, nextAt, recoveryUntil}
