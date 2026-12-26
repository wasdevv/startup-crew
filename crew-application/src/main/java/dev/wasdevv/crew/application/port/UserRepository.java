package dev.wasdevv.crew.application.port;

import java.util.Optional;

public interface UserRepository {

    Optional<UserAccount> findByEmail(String email);

    boolean insert(UserAccount account);
}
