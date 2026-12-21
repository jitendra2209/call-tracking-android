<?php
/**
 * Call Tracking Webhook Endpoint (Reference / Deployable PHP 8+ Implementation)
 *
 * Deploy target: https://roneglobal.in/r1demo/salesmax-webhook.php
 *
 * Recommended php.ini / .user.ini settings for 10 MB M4A/WAV Base64 uploads (~13.5 MB JSON):
 *   post_max_size = 20M
 *   upload_max_filesize = 20M
 *   memory_limit = 128M
 *   max_execution_time = 60
 */

declare(strict_types=1);

header('Content-Type: application/json; charset=utf-8');

const MAX_REQUEST_BYTES = 16 * 1024 * 1024; // 16 MB max raw JSON (~10 MB audio in Base64 + metadata)
const MAX_AUDIO_BYTES   = 10 * 1024 * 1024; // 10 MB decoded binary limit
const RECORDINGS_DIR    = __DIR__ . '/private_recordings';

// Configure database connection via environment variables or local config file outside webroot.
function getDatabaseConnection(): PDO
{
    $host = getenv('CALL_TRACKER_DB_HOST') ?: '127.0.0.1';
    $port = getenv('CALL_TRACKER_DB_PORT') ?: '3306';
    $name = getenv('CALL_TRACKER_DB_NAME') ?: 'call_tracker';
    $user = getenv('CALL_TRACKER_DB_USER') ?: 'call_tracker_user';
    $pass = getenv('CALL_TRACKER_DB_PASS') ?: '';

    $dsn = sprintf('mysql:host=%s;port=%s;dbname=%s;charset=utf8mb4', $host, $port, $name);
    return new PDO($dsn, $user, $pass, [
        PDO::ATTR_ERRMODE            => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
        PDO::ATTR_EMULATE_PREPARES   => false,
    ]);
}

function respondJson(
    int $statusCode,
    bool $success,
    ?string $eventId,
    bool $callSaved,
    ?bool $recordingSaved,
    string $message
): never {
    http_response_code($statusCode);
    echo json_encode([
        'success'         => $success,
        'status'          => $success ? 'success' : 'error',
        'event_id'        => $eventId,
        'call_saved'      => $callSaved,
        'recording_saved' => $recordingSaved,
        'message'         => $message,
    ], JSON_UNESCAPED_SLASHES);
    exit;
}

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') {
    respondJson(405, false, null, false, null, 'Method Not Allowed. Use POST.');
}

// Enforce Content-Length limit early when provided
$contentLength = isset($_SERVER['CONTENT_LENGTH']) ? (int) $_SERVER['CONTENT_LENGTH'] : 0;
if ($contentLength > MAX_REQUEST_BYTES) {
    respondJson(413, false, null, false, null, 'Request payload exceeds maximum allowed size.');
}

$rawBody = file_get_contents('php://input', false, null, 0, MAX_REQUEST_BYTES + 1);
if ($rawBody === false || $rawBody === '') {
    respondJson(400, false, null, false, null, 'Empty request body.');
}
if (strlen($rawBody) > MAX_REQUEST_BYTES) {
    respondJson(413, false, null, false, null, 'Request payload exceeds maximum allowed size.');
}

$payload = json_decode($rawBody, true);
if (!is_array($payload) || json_last_error() !== JSON_ERROR_NONE) {
    respondJson(400, false, null, false, null, 'Malformed JSON payload.');
}

// Validate required call fields
$eventId = isset($payload['event_id']) && is_string($payload['event_id'])
    ? trim($payload['event_id'])
    : '';

if ($eventId === '' || !preg_match('/^[A-Za-z0-9_-]{4,128}$/', $eventId)) {
    respondJson(400, false, null, false, null, 'Invalid or missing event_id.');
}

$eventName = isset($payload['event']) && is_string($payload['event']) ? trim($payload['event']) : '';
$callType = isset($payload['call_type']) && is_string($payload['call_type']) ? trim($payload['call_type']) : '';
$callStatus = isset($payload['call_status']) && is_string($payload['call_status']) ? trim($payload['call_status']) : '';
$callDate = isset($payload['call_date']) && is_string($payload['call_date']) ? trim($payload['call_date']) : '';
$callTime = isset($payload['call_time']) && is_string($payload['call_time']) ? trim($payload['call_time']) : '';
$durationSeconds = isset($payload['duration_seconds']) && is_numeric($payload['duration_seconds'])
    ? (int) $payload['duration_seconds']
    : -1;

if (
    $eventName === '' ||
    !in_array($callType, ['incoming', 'outgoing', 'missed', 'rejected', 'unknown'], true) ||
    !in_array($callStatus, ['answered', 'missed', 'rejected', 'unknown'], true) ||
    !preg_match('/^\d{4}-\d{2}-\d{2}$/', $callDate) ||
    !preg_match('/^\d{2}:\d{2}:\d{2}$/', $callTime) ||
    $durationSeconds < 0
) {
    respondJson(400, false, $eventId, false, null, 'Missing or invalid required call metadata fields.');
}

$phoneNumber = isset($payload['phone_number']) && is_string($payload['phone_number'])
    ? mb_substr(trim($payload['phone_number']), 0, 64)
    : null;
$contactName = isset($payload['contact_name']) && is_string($payload['contact_name'])
    ? mb_substr(trim($payload['contact_name']), 0, 191)
    : null;
$devicePlatform = isset($payload['device_platform']) && is_string($payload['device_platform'])
    ? mb_substr(trim($payload['device_platform']), 0, 32)
    : 'Android';
$recordingAvailable = !empty($payload['recording_available']);

// Validate nullable location fields
$latitude = null;
$longitude = null;
$locationName = null;

if (isset($payload['latitude']) && $payload['latitude'] !== null) {
    if (!is_numeric($payload['latitude'])) {
        respondJson(400, false, $eventId, false, null, 'Invalid latitude.');
    }
    $latVal = (float) $payload['latitude'];
    if ($latVal < -90.0 || $latVal > 90.0) {
        respondJson(400, false, $eventId, false, null, 'Latitude out of range.');
    }
    $latitude = $latVal;
}

if (isset($payload['longitude']) && $payload['longitude'] !== null) {
    if (!is_numeric($payload['longitude'])) {
        respondJson(400, false, $eventId, false, null, 'Invalid longitude.');
    }
    $lngVal = (float) $payload['longitude'];
    if ($lngVal < -180.0 || $lngVal > 180.0) {
        respondJson(400, false, $eventId, false, null, 'Longitude out of range.');
    }
    $longitude = $lngVal;
}

if (isset($payload['location_name']) && is_string($payload['location_name'])) {
    $trimmedLocation = trim($payload['location_name']);
    $locationName = $trimmedLocation !== '' ? mb_substr($trimmedLocation, 0, 255) : null;
}

// Validate & decode optional Base64 audio BEFORE opening database transaction
$hasRecordingObject = isset($payload['recording']) && $payload['recording'] !== null;
$decodedAudioBytes = null;
$serverRecordingFileName = null;
$serverRecordingPath = null;
$verifiedMimeType = null;
$verifiedFileSize = null;

if ($hasRecordingObject) {
    if (!is_array($payload['recording'])) {
        respondJson(400, false, $eventId, false, false, 'Invalid recording object.');
    }

    $recObj = $payload['recording'];
    $clientFileName = isset($recObj['file_name']) && is_string($recObj['file_name'])
        ? basename(trim($recObj['file_name']))
        : '';
    $reportedMime = isset($recObj['mime_type']) && is_string($recObj['mime_type'])
        ? strtolower(trim($recObj['mime_type']))
        : '';
    $base64Data = isset($recObj['file_data']) && is_string($recObj['file_data'])
        ? trim($recObj['file_data'])
        : '';

    if ($base64Data === '') {
        respondJson(400, false, $eventId, false, false, 'Empty Base64 recording data.');
    }

    $clientExt = strtolower(pathinfo($clientFileName, PATHINFO_EXTENSION));
    $allowedMimes = ['audio/mp4', 'audio/x-m4a', 'audio/m4a', 'audio/wav', 'audio/x-wav', 'audio/wave'];
    if (!in_array($reportedMime, $allowedMimes, true) || !in_array($clientExt, ['m4a', 'wav'], true)) {
        respondJson(415, false, $eventId, false, false, 'Unsupported recording MIME type or extension. Only M4A and WAV are allowed.');
    }

    // Reject whitespace/corrupted Base64 strictly
    $cleanBase64 = preg_replace('/\s+/', '', $base64Data);
    $decoded = base64_decode($cleanBase64, true);
    if ($decoded === false || $decoded === '') {
        respondJson(400, false, $eventId, false, false, 'Invalid Base64 audio payload.');
    }

    $decodedLen = strlen($decoded);
    if ($decodedLen > MAX_AUDIO_BYTES) {
        respondJson(413, false, $eventId, false, false, 'Decoded audio exceeds maximum server limit (10 MB).');
    }

    // Verify actual container magic bytes
    $isWav = $decodedLen >= 12 && substr($decoded, 0, 4) === 'RIFF' && substr($decoded, 8, 4) === 'WAVE';
    $isM4a = $decodedLen >= 12 && substr($decoded, 4, 4) === 'ftyp';

    if ($clientExt === 'wav' && $isWav) {
        $verifiedExt = 'wav';
        $verifiedMimeType = 'audio/wav';
    } elseif ($clientExt === 'm4a' && $isM4a) {
        $verifiedExt = 'm4a';
        $verifiedMimeType = 'audio/mp4';
    } else {
        respondJson(415, false, $eventId, false, false, 'Decoded audio bytes do not match M4A or WAV signature.');
    }

    // Generate server-controlled safe filename (prevent path traversal / collisions)
    $digits = preg_replace('/\D+/', '', $phoneNumber ?? '') ?: 'unknown';
    if (strlen($digits) > 10) {
        $digits = substr($digits, -10);
    }
    $compactDate = str_replace('-', '', $callDate);
    $compactTime = str_replace(':', '', $callTime);
    $shortEventHash = substr(hash('sha256', $eventId), 0, 12);

    $serverRecordingFileName = sprintf('%s_%s_%s_%s.%s', $digits, $compactDate, $compactTime, $shortEventHash, $verifiedExt);
    $decodedAudioBytes = $decoded;
    $verifiedFileSize = $decodedLen;
}

$writtenAudioFilePath = null;

try {
    if ($decodedAudioBytes !== null && $serverRecordingFileName !== null) {
        if (!is_dir(RECORDINGS_DIR) && !mkdir(RECORDINGS_DIR, 0750, true) && !is_dir(RECORDINGS_DIR)) {
            error_log("call-tracker: failed to initialize recordings directory for event_id=$eventId");
            respondJson(500, false, $eventId, false, false, 'Failed to prepare recording storage.');
        }

        // Protect recording directory against script execution if exposed under Apache
        $htaccessPath = RECORDINGS_DIR . '/.htaccess';
        if (!file_exists($htaccessPath)) {
            @file_put_contents($htaccessPath, "Require all denied\nphp_flag engine off\nOptions -ExecCGI\n");
        }

        $targetPath = RECORDINGS_DIR . '/' . basename($serverRecordingFileName);
        $tempPath = RECORDINGS_DIR . '/.tmp_' . bin2hex(random_bytes(8));

        $bytesWritten = file_put_contents($tempPath, $decodedAudioBytes, LOCK_EX);
        if ($bytesWritten === false || $bytesWritten !== $verifiedFileSize || !rename($tempPath, $targetPath)) {
            @unlink($tempPath);
            error_log("call-tracker: failed writing recording file for event_id=$eventId");
            respondJson(500, false, $eventId, false, false, 'Failed to save audio recording on disk.');
        }

        @chmod($targetPath, 0640);
        $writtenAudioFilePath = $targetPath;
        $serverRecordingPath = basename($serverRecordingFileName);
    }

    $pdo = getDatabaseConnection();
    $pdo->beginTransaction();

    $upsertSql = <<<SQL
INSERT INTO call_events (
    event_id,
    event_name,
    phone_number,
    contact_name,
    call_type,
    call_status,
    call_date,
    call_time,
    duration_seconds,
    recording_available,
    recording_file_name,
    recording_mime_type,
    recording_file_size,
    recording_storage_path,
    device_platform,
    latitude,
    longitude,
    location_name,
    created_at,
    updated_at
) VALUES (
    :event_id,
    :event_name,
    :phone_number,
    :contact_name,
    :call_type,
    :call_status,
    :call_date,
    :call_time,
    :duration_seconds,
    :recording_available,
    :recording_file_name,
    :recording_mime_type,
    :recording_file_size,
    :recording_storage_path,
    :device_platform,
    :latitude,
    :longitude,
    :location_name,
    NOW(),
    NOW()
)
ON DUPLICATE KEY UPDATE
    phone_number = COALESCE(VALUES(phone_number), phone_number),
    contact_name = COALESCE(VALUES(contact_name), contact_name),
    call_type = VALUES(call_type),
    call_status = VALUES(call_status),
    call_date = VALUES(call_date),
    call_time = VALUES(call_time),
    duration_seconds = VALUES(duration_seconds),
    recording_available = IF(VALUES(recording_available) = 1 OR recording_available = 1, 1, 0),
    recording_file_name = COALESCE(VALUES(recording_file_name), recording_file_name),
    recording_mime_type = COALESCE(VALUES(recording_mime_type), recording_mime_type),
    recording_file_size = COALESCE(VALUES(recording_file_size), recording_file_size),
    recording_storage_path = COALESCE(VALUES(recording_storage_path), recording_storage_path),
    device_platform = VALUES(device_platform),
    latitude = COALESCE(VALUES(latitude), latitude),
    longitude = COALESCE(VALUES(longitude), longitude),
    location_name = COALESCE(VALUES(location_name), location_name),
    updated_at = NOW()
SQL;

    $stmt = $pdo->prepare($upsertSql);
    $stmt->execute([
        ':event_id'               => $eventId,
        ':event_name'             => $eventName,
        ':phone_number'           => $phoneNumber,
        ':contact_name'           => $contactName,
        ':call_type'              => $callType,
        ':call_status'            => $callStatus,
        ':call_date'              => $callDate,
        ':call_time'              => $callTime,
        ':duration_seconds'       => $durationSeconds,
        ':recording_available'    => ($recordingAvailable || $writtenAudioFilePath !== null) ? 1 : 0,
        ':recording_file_name'    => $serverRecordingFileName,
        ':recording_mime_type'    => $verifiedMimeType,
        ':recording_file_size'    => $verifiedFileSize,
        ':recording_storage_path' => $serverRecordingPath,
        ':device_platform'        => $devicePlatform,
        ':latitude'               => $latitude,
        ':longitude'              => $longitude,
        ':location_name'          => $locationName,
    ]);

    $pdo->commit();

    if ($writtenAudioFilePath !== null) {
        respondJson(200, true, $eventId, true, true, 'Call and recording saved successfully');
    }

    respondJson(200, true, $eventId, true, null, 'Call saved successfully');
} catch (Throwable $e) {
    if (isset($pdo) && $pdo instanceof PDO && $pdo->inTransaction()) {
        $pdo->rollBack();
    }
    // Remove newly written audio if database upsert failed so retries remain clean
    if ($writtenAudioFilePath !== null && is_file($writtenAudioFilePath)) {
        @unlink($writtenAudioFilePath);
    }

    error_log('call-tracker: webhook processing error for event_id=' . $eventId . ' err=' . $e->getMessage());
    respondJson(
        500,
        false,
        $eventId,
        false,
        $hasRecordingObject ? false : null,
        'Server database error while saving call event.'
    );
}
