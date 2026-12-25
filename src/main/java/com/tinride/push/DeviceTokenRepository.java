package com.tinride.push;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, UUID> {

    Optional<DeviceToken> findByToken(String token);

    /** The tokens of the account's current phone: the only ones pushed to. */
    @Query("select t from DeviceToken t where t.user.id = ?1 and t.deviceId = t.user.activeDeviceId")
    List<DeviceToken> findLive(UUID userId);

    @Query("select count(t) > 0 from DeviceToken t where t.user.id = ?1 and t.deviceId = t.user.activeDeviceId")
    boolean hasLive(UUID userId);

    List<DeviceToken> findByUserIdAndDeviceId(UUID userId, String deviceId);

    @Modifying
    @Query("delete from DeviceToken t where t.user.id = ?1 and t.deviceId = ?2")
    int deleteByUserIdAndDeviceId(UUID userId, String deviceId);

    @Modifying
    @Query("delete from DeviceToken t where t.token = ?1")
    int deleteByToken(String token);

    List<DeviceToken> findByUserId(UUID userId);

    int deleteByUserId(UUID userId);
}
