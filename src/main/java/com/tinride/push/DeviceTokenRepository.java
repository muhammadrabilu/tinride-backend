package com.tinride.push;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, UUID> {

    Optional<DeviceToken> findByToken(String token);

    List<DeviceToken> findByUserId(UUID userId);

    /** Tokens whose login session is still on: the only ones pushed to. */
    @Query("select t from DeviceToken t where t.user.id = ?1 and exists (select s from AuthSession s where s.id = t.sessionId and s.endedAt is null)")
    List<DeviceToken> findLive(UUID userId);

    @Query("select count(t) > 0 from DeviceToken t where t.user.id = ?1 and exists (select s from AuthSession s where s.id = t.sessionId and s.endedAt is null)")
    boolean hasLive(UUID userId);

    @Modifying
    @Query("delete from DeviceToken t where t.token = ?1")
    int deleteByToken(String token);
}
