-- [T-18] KEYS: queue, heartbeat, admissions, room state. Join and status use the same snapshot.
local member = ARGV[1]
local now = tonumber(ARGV[2])
local joining = ARGV[3] == 'join'
local closesAt = tonumber(ARGV[4])
local retention = tonumber(ARGV[5])
local heartbeatTimeout = tonumber(ARGV[6])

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

local lastSeen = tonumber(redis.call('ZSCORE', KEYS[2], member))
if lastSeen and lastSeen <= now - heartbeatTimeout then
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
local admitted = tonumber(redis.call('HGET', KEYS[4], 'initialAdmitted')) or 0
local nextAt = tonumber(redis.call('HGET', KEYS[4], 'nextAt')) or 0
return {'WAITING', rank, admitted, nextAt}
