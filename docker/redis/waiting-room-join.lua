if not redis.call('ZSCORE', KEYS[2], ARGV[1]) then
    local sequence = redis.call('INCR', KEYS[1])
    redis.call('ZADD', KEYS[2], sequence, ARGV[1])
end

return redis.call('ZRANK', KEYS[2], ARGV[1])
