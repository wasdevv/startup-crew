package dev.wasdevv.crew.infrastructure.testing;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

public final class QueryCounter {

    private final Queue<String> executed = new ConcurrentLinkedQueue<>();

    public DataSource wrap(DataSource target) {
        return new CountingDataSource(target);
    }

    public int count(Runnable work) {
        executed.clear();
        work.run();
        return executed.size();
    }

    public List<String> statements() {
        return List.copyOf(executed);
    }

    private Connection connection(Connection target) {
        return proxy(Connection.class, target, (method, args, result) -> switch (result) {
            case CallableStatement statement -> statement(CallableStatement.class, statement, (String) args[0]);
            case PreparedStatement statement -> statement(PreparedStatement.class, statement, (String) args[0]);
            case Statement statement -> statement(Statement.class, statement, null);
            case null, default -> result;
        });
    }

    private <T extends Statement> T statement(Class<T> type, T target, String prepared) {
        return proxy(type, target, (method, args, result) -> {
            if (method.getName().startsWith("execute")) {
                executed.add(prepared == null && args != null ? String.valueOf(args[0]) : String.valueOf(prepared));
            }
            return result;
        });
    }

    private static <T> T proxy(Class<T> type, T target, Interceptor interceptor) {
        InvocationHandler handler = (proxy, method, args) -> {
            try {
                return interceptor.after(method, args, method.invoke(target, args));
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        };
        return type.cast(Proxy.newProxyInstance(
                QueryCounter.class.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private interface Interceptor {
        Object after(Method method, Object[] args, Object result);
    }

    private final class CountingDataSource extends DelegatingDataSource {

        private CountingDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return connection(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return connection(super.getConnection(username, password));
        }
    }
}
