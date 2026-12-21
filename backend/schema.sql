-- MySQL / MariaDB schema for backend/salesmax-webhook.php

CREATE TABLE IF NOT EXISTS call_events (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_id VARCHAR(128) NOT NULL,
    event_name VARCHAR(64) NOT NULL DEFAULT 'call_completed',
    phone_number VARCHAR(64) NULL,
    contact_name VARCHAR(191) NULL,
    call_type ENUM('incoming', 'outgoing', 'missed', 'rejected', 'unknown') NOT NULL,
    call_status ENUM('answered', 'missed', 'rejected', 'unknown') NOT NULL,
    call_date DATE NOT NULL,
    call_time TIME NOT NULL,
    duration_seconds INT UNSIGNED NOT NULL DEFAULT 0,
    recording_available TINYINT(1) NOT NULL DEFAULT 0,
    recording_file_name VARCHAR(255) NULL,
    recording_mime_type VARCHAR(64) NULL,
    recording_file_size BIGINT UNSIGNED NULL,
    recording_storage_path VARCHAR(255) NULL,
    device_platform VARCHAR(32) NOT NULL DEFAULT 'Android',
    latitude DECIMAL(10, 7) NULL,
    longitude DECIMAL(10, 7) NULL,
    location_name VARCHAR(255) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uniq_event_id (event_id),
    KEY idx_call_date (call_date),
    KEY idx_phone_number (phone_number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
