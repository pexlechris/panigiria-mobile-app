<?php
declare(strict_types=1);

const RATE_LIMIT_MAX_FAILURES = 10;
const RATE_LIMIT_WINDOW = 900; // seconds

const ROLE_LEVELS = ['viewer' => 1, 'admin' => 2];

/**
 * Reads the token from the X-Token header (preferred, never stripped by Apache)
 * or from "Authorization: Bearer ...".
 */
function request_token(): string
{
    $token = (string) ($_SERVER['HTTP_X_TOKEN'] ?? '');
    if ($token === '') {
        $header = (string) ($_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '');
        if (preg_match('/^Bearer\s+(\S+)$/i', $header, $m)) {
            $token = $m[1];
        }
    }
    return trim($token);
}

/**
 * Validates the request token and the required role. Returns ['label' => ..., 'role' => ...].
 * Tokens are stored in config only as SHA-256 hashes; comparison is constant-time.
 */
function require_auth(string $minRole = 'viewer'): array
{
    $ip = client_ip();
    rate_limit_check($ip);

    $token = request_token();
    $match = null;
    if ($token !== '') {
        $hash = hash('sha256', $token);
        foreach ((array) cfg('tokens', []) as $entry) {
            $stored = strtolower((string) ($entry['sha256'] ?? ''));
            if ($stored !== '' && hash_equals($stored, $hash)) {
                $match = $entry;
            }
        }
    }

    if ($match === null) {
        rate_limit_fail($ip);
        throw new ApiError(401, 'Λάθος ή κενό token', 'unauthorized');
    }

    $role = isset(ROLE_LEVELS[$match['role'] ?? '']) ? $match['role'] : 'viewer';
    if (ROLE_LEVELS[$role] < ROLE_LEVELS[$minRole]) {
        throw new ApiError(403, 'Το token αυτό επιτρέπει μόνο προβολή', 'forbidden');
    }

    return ['label' => (string) ($match['label'] ?? ''), 'role' => $role];
}

function rate_limit_file(string $ip): string
{
    return DATA_DIR . '/ratelimit/' . hash('sha256', $ip) . '.json';
}

function rate_limit_check(string $ip): void
{
    $file = rate_limit_file($ip);
    if (!is_file($file)) {
        return;
    }
    $data = json_decode((string) @file_get_contents($file), true);
    if (!is_array($data)) {
        return;
    }
    $since = (int) ($data['since'] ?? 0);
    if (time() - $since > RATE_LIMIT_WINDOW) {
        @unlink($file);
        return;
    }
    if ((int) ($data['count'] ?? 0) >= RATE_LIMIT_MAX_FAILURES) {
        header('Retry-After: ' . max(1, RATE_LIMIT_WINDOW - (time() - $since)));
        throw new ApiError(429, 'Πολλές αποτυχημένες προσπάθειες. Δοκίμασε ξανά σε λίγα λεπτά.', 'rate_limited');
    }
}

function rate_limit_fail(string $ip): void
{
    $file = rate_limit_file($ip);
    $data = is_file($file) ? json_decode((string) @file_get_contents($file), true) : null;
    if (!is_array($data) || time() - (int) ($data['since'] ?? 0) > RATE_LIMIT_WINDOW) {
        $data = ['since' => time(), 'count' => 0];
    }
    $data['count'] = (int) $data['count'] + 1;
    try {
        atomic_write($file, (string) json_encode($data));
    } catch (Throwable) {
        // Rate limiting must never break the request itself.
    }
}
