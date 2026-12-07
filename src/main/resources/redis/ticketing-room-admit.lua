-- [T-18] Atomically grant admission and update the per-room batch budget.
local now = tonumber(ARGV[1])
local initialLimit = tonumber(ARGV[2])
local batchLimit = tonumber(ARGV[3])
local interval = tonumber(ARGV[4])
local ttl = tonumber(ARGV[5])
local staleBefore = now - tonumber(ARGV[6])
local closesAt = math.min(tonumber(ARGV[7]), tonumber(redis.call('HGET', KEYS[4], 'closesAt')) or 0)
if now >= closesAt then return 0 end
if now < waitingRoomRecoveryUntil(KEYS[1], KEYS[4], now, tonumber(ARGV[8])) then return 0 end

for _, member in ipairs(redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', staleBefore, 'LIMIT', 0, 200)) do
    redis.call('ZREM', KEYS[1], member)
    redis.call('ZREM', KEYS[2], member)
end
-- Expired admissions stay one more TTL so a late hold can say "admission expired" instead of "enter first".
redis.call('ZREMRANGEBYSCORE', KEYS[3], '-inf', now - ttl)

local initialAdmitted = tonumber(redis.call('HGET', KEYS[4], 'initialAdmitted')) or 0
local initial = initialAdmitted < initialLimit
local nextAt = tonumber(redis.call('HGET', KEYS[4], 'nextAt')) or 0
if not initial and now < nextAt then return 0 end

local limit = initial and (initialLimit - initialAdmitted) or batchLimit
local admitted = 0
for _, member in ipairs(redis.call('ZRANGE', KEYS[1], 0, limit - 1)) do
    local lastSeen = tonumber(redis.call('ZSCORE', KEYS[2], member))
    if lastSeen and lastSeen > staleBefore then
        redis.call('ZADD', KEYS[3], math.min(now + ttl, closesAt), member)
        admitted = admitted + 1
    end
    redis.call('ZREM', KEYS[1], member)
    redis.call('ZREM', KEYS[2], member)
end
if admitted == 0 then return 0 end

redis.call('PEXPIREAT', KEYS[3], closesAt + ttl)
if initial then
    initialAdmitted = redis.call('HINCRBY', KEYS[4], 'initialAdmitted', admitted)
    if initialAdmitted == initialLimit then redis.call('HSET', KEYS[4], 'nextAt', now + interval) end
else
    redis.call('HSET', KEYS[4], 'nextAt', now + interval)
end
return admitted
