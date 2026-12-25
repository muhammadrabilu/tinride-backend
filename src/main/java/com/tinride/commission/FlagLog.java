package com.tinride.commission;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Each time a driver was flagged or cleared, why, and by whom (null: the system), for the driver's history. */
@Entity
@Immutable
@Table(name = "driver_flag_log", indexes = @Index(name = "ix_driver_flag_log_driver", columnList = "driverId"))
public class FlagLog {

    @Id
    @GeneratedValue
    private UUID id;
    @Column(nullable = false)
    private UUID driverId;
    @Column(nullable = false)
    private boolean flagged;
    private String reason;
    private String byName;
    @Column(nullable = false)
    private long owed;
    @Column(nullable = false)
    private Instant at;

    protected FlagLog() {
    }

    public FlagLog(UUID driverId, boolean flagged, String reason, String byName, long owed, Instant at) {
        this.driverId = driverId;
        this.flagged = flagged;
        this.reason = reason;
        this.byName = byName;
        this.owed = owed;
        this.at = at;
    }

    public boolean isFlagged() { return flagged; }
    public String getReason() { return reason; }
    public String getByName() { return byName; }
    public long getOwed() { return owed; }
    public Instant getAt() { return at; }
}
