package com.popcon.systemstatus.service;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.springframework.stereotype.Component;

/** [A] 메인 앱 → MySQL 쿼리 수를 센다. MyBatis로 나간 것만 센다 (JPA 쿼리는 빠진다) */
@Component
@Intercepts({
        @Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}),
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
})
public class QueryCountInterceptor implements Interceptor {
    static final String KEY = "sql";
    private static final String OWN_MAPPER = "com.popcon.systemstatus.";

    private final TrafficCounter counter;

    public QueryCountInterceptor(TrafficCounter counter) {
        this.counter = counter;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        MappedStatement statement = (MappedStatement) invocation.getArgs()[0];
        // 상태 화면이 스스로 던진 쿼리는 빼고 센다
        if (!statement.getId().startsWith(OWN_MAPPER)) counter.add(KEY);
        return invocation.proceed();
    }
}
