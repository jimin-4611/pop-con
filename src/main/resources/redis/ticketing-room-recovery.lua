-- [T-18] The first operation after a Redis restart gives an existing queue time to reconnect.
local function waitingRoomRecoveryUntil(queueKey, stateKey, now, graceMillis)
    local runId = string.match(redis.call('INFO', 'server'), 'run_id:([^\r\n]+)')
    if not runId then error('Redis run_id is missing') end

    local fields = redis.call('HMGET', stateKey, 'redisRunId', 'recoveryUntil')
    if fields[1] == runId then return tonumber(fields[2]) or 0 end

    local recoveryUntil = redis.call('EXISTS', queueKey) == 1 and now + graceMillis or 0
    redis.call('HSET', stateKey, 'redisRunId', runId, 'recoveryUntil', recoveryUntil)
    return recoveryUntil
end
