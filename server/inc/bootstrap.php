<?php
declare(strict_types=1);

const API_VERSION = 1;

define('APP_ROOT', dirname(__DIR__));
define('DATA_DIR', APP_ROOT . '/data');
define('IMAGES_DIR', APP_ROOT . '/images');
define('LOGS_DIR', APP_ROOT . '/logs');

require __DIR__ . '/util.php';
require __DIR__ . '/logger.php';
require __DIR__ . '/auth.php';
require __DIR__ . '/store.php';
require __DIR__ . '/images.php';
require __DIR__ . '/gemini.php';

/**
 * Loads inc/config.php once. Returns null when the server has not been configured yet.
 */
function config_array(): ?array
{
    static $config = false;
    if ($config === false) {
        $file = __DIR__ . '/config.php';
        $config = is_file($file) ? require $file : null;
    }
    return is_array($config) ? $config : null;
}

function cfg(string $key, mixed $default = null): mixed
{
    $c = config_array();
    return $c[$key] ?? $default;
}

date_default_timezone_set((string) cfg('timezone', 'Europe/Athens'));
mb_internal_encoding('UTF-8');
Logger::registerFatalHandler();
