package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.application.port.UserRepository;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class FakeUsers implements UserRepository {

    private final Map<String, UserAccount> accounts = new ConcurrentHashMap<>();

    @Override
    public Optional<UserAccount> findByEmail(String email) {
        return Optional.ofNullable(accounts.get(email));
    }

    @Override
    public boolean insert(UserAccount account) {
        return accounts.putIfAbsent(account.email(), account) == null;
    }
}
