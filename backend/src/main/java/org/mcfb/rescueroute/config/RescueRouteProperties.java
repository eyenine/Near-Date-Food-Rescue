package org.mcfb.rescueroute.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings from application.properties or environment (RESCUEROUTE_DATA_DIR etc.).
 * dataDir: folder holding the competition CSV exports (read-only).
 * stateFile: local JSON file for staff workflow state (offers, audit log). Never Primarius.
 * snapshotDate: date the inventory export was taken (data/README: 6:30 AM Fri Dec 11, 2026).
 */
@ConfigurationProperties(prefix = "rescueroute")
public record RescueRouteProperties(String dataDir, String stateFile, String snapshotDate, String syntheticDir) {
}
