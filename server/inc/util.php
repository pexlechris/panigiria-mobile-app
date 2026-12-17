<?php
declare(strict_types=1);

/**
 * Error that is returned to the client as JSON with the given HTTP status.
 * Messages are user-facing (shown in the app), so they are in Greek.
 */
final class ApiError extends RuntimeException
{
    public function __construct(
        public readonly int $status,
        string $message,
        public readonly string $errorCode = 'error'
    ) {
        parent::__construct($message);
    }
}

function json_out(array $data, int $status = 200): never
{
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    header('X-Content-Type-Options: nosniff');
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}

function json_error(int $status, string $code, string $message): never
{
    json_out(['ok' => false, 'error' => ['code' => $code, 'message' => $message]], $status);
}

function require_method(string $method): void
{
    if (($_SERVER['REQUEST_METHOD'] ?? 'GET') !== $method) {
        throw new ApiError(405, 'Μη επιτρεπτή μέθοδος', 'method_not_allowed');
    }
}

function now_iso(): string
{
    return date('c');
}

function client_ip(): string
{
    return (string) ($_SERVER['REMOTE_ADDR'] ?? '0.0.0.0');
}

/**
 * Trims a value and returns null for empty strings; cuts it to $max characters.
 */
function clean_str(mixed $value, int $max): ?string
{
    if ($value === null || is_array($value) || is_object($value)) {
        return null;
    }
    $s = trim(preg_replace('/[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]/u', '', (string) $value) ?? '');
    if ($s === '') {
        return null;
    }
    return mb_substr($s, 0, $max);
}

function valid_date(?string $date): bool
{
    if ($date === null || !preg_match('/^(\d{4})-(\d{2})-(\d{2})$/', $date, $m)) {
        return false;
    }
    return checkdate((int) $m[2], (int) $m[3], (int) $m[1]);
}

function valid_time(?string $time): bool
{
    return $time !== null && (bool) preg_match('/^([01]\d|2[0-3]):[0-5]\d$/', $time);
}

function valid_id(mixed $id): bool
{
    return is_string($id) && (bool) preg_match('/^[A-Za-z0-9-]{8,64}$/', $id);
}

/**
 * Normalizes the editable event fields coming from the app or from the AI.
 * Returns null for date/time when they are not valid.
 */
function normalize_fields(array $in): array
{
    $date = clean_str($in['date'] ?? null, 10);
    $time = clean_str($in['time'] ?? null, 5);
    if ($time !== null && preg_match('/^(\d{1,2})[:.](\d{2})$/', $time, $m)) {
        $time = sprintf('%02d:%02d', (int) $m[1], (int) $m[2]);
    }
    return [
        'title'    => clean_str($in['title'] ?? null, 200),
        'date'     => valid_date($date) ? $date : null,
        'time'     => valid_time($time) ? $time : null,
        'location' => clean_str($in['location'] ?? null, 300),
        'price'    => clean_str($in['price'] ?? null, 200),
        'artists'  => clean_str($in['artists'] ?? null, 500),
        'phone'    => clean_str($in['phone'] ?? null, 100),
        'notes'    => clean_str($in['notes'] ?? null, 2000),
    ];
}

/**
 * "2027-07-25" -> "Κυριακή 25 Ιουλίου 2027" (no intl extension needed).
 */
function greek_date(string $date): string
{
    static $days = ['Κυριακή', 'Δευτέρα', 'Τρίτη', 'Τετάρτη', 'Πέμπτη', 'Παρασκευή', 'Σάββατο'];
    static $months = ['Ιανουαρίου', 'Φεβρουαρίου', 'Μαρτίου', 'Απριλίου', 'Μαΐου', 'Ιουνίου',
        'Ιουλίου', 'Αυγούστου', 'Σεπτεμβρίου', 'Οκτωβρίου', 'Νοεμβρίου', 'Δεκεμβρίου'];
    $ts = strtotime($date);
    if ($ts === false) {
        return $date;
    }
    return sprintf('%s %d %s %s', $days[(int) date('w', $ts)], (int) date('j', $ts), $months[(int) date('n', $ts) - 1], date('Y', $ts));
}

/**
 * Absolute URL of the app folder (e.g. https://www.example.com/panigiria-app/), proxy/Cloudflare aware.
 */
function base_url(): string
{
    $https = (!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off')
        || strtolower((string) ($_SERVER['HTTP_X_FORWARDED_PROTO'] ?? '')) === 'https'
        || str_contains((string) ($_SERVER['HTTP_CF_VISITOR'] ?? ''), 'https');
    $host = preg_replace('/[^A-Za-z0-9.\-:]/', '', (string) ($_SERVER['HTTP_HOST'] ?? 'localhost'));
    $path = (string) strtok((string) ($_SERVER['REQUEST_URI'] ?? '/'), '?');
    $dir = rtrim(dirname($path . 'x'), '/');
    return ($https ? 'https' : 'http') . '://' . $host . $dir . '/';
}

/**
 * Greek-aware slug: "Πανηγύρι Αγίας Μαρίνας" -> "panigyri-agias-marinas".
 */
function slugify(?string $text, int $maxLength = 60): string
{
    $s = mb_strtolower((string) $text);

    $map = [
        'ου' => 'ou', 'ού' => 'ou', 'αι' => 'ai', 'αί' => 'ai', 'ει' => 'ei', 'εί' => 'ei', 'οι' => 'oi', 'οί' => 'oi',
        'α' => 'a', 'ά' => 'a', 'β' => 'v', 'γ' => 'g', 'δ' => 'd', 'ε' => 'e', 'έ' => 'e', 'ζ' => 'z',
        'η' => 'i', 'ή' => 'i', 'θ' => 'th', 'ι' => 'i', 'ί' => 'i', 'ϊ' => 'i', 'ΐ' => 'i', 'κ' => 'k',
        'λ' => 'l', 'μ' => 'm', 'ν' => 'n', 'ξ' => 'x', 'ο' => 'o', 'ό' => 'o', 'π' => 'p', 'ρ' => 'r',
        'σ' => 's', 'ς' => 's', 'τ' => 't', 'υ' => 'y', 'ύ' => 'y', 'ϋ' => 'y', 'ΰ' => 'y', 'φ' => 'f',
        'χ' => 'ch', 'ψ' => 'ps', 'ω' => 'o', 'ώ' => 'o',
    ];
    $s = strtr($s, $map);

    if (function_exists('iconv')) {
        $converted = @iconv('UTF-8', 'ASCII//TRANSLIT//IGNORE', $s);
        if ($converted !== false) {
            $s = $converted;
        }
    }

    $s = preg_replace('/[^a-z0-9]+/', '-', strtolower($s)) ?? '';
    $s = trim($s, '-');
    if (strlen($s) > $maxLength) {
        $s = rtrim(substr($s, 0, $maxLength), '-');
    }
    return $s !== '' ? $s : 'event';
}

/**
 * Writes a file atomically (temp file + rename) so readers never see half-written content.
 */
function atomic_write(string $path, string $content): void
{
    $dir = dirname($path);
    if (!is_dir($dir) && !mkdir($dir, 0755, true) && !is_dir($dir)) {
        throw new ApiError(500, 'Αδυναμία δημιουργίας φακέλου', 'fs_error');
    }
    $tmp = $path . '.tmp-' . bin2hex(random_bytes(4));
    if (file_put_contents($tmp, $content) === false) {
        throw new ApiError(500, 'Αδυναμία εγγραφής αρχείου', 'fs_error');
    }
    if (!rename($tmp, $path)) {
        @unlink($tmp);
        throw new ApiError(500, 'Αδυναμία εγγραφής αρχείου', 'fs_error');
    }
}
