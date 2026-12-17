<?php
declare(strict_types=1);

/**
 * Monthly error logs in logs/errors-YYYY-MM.log (blocked from the web by logs/.htaccess).
 * Never throws: a logging problem must not change the API response.
 */
final class Logger
{
    private const MAX_LINE = 2000; // bytes
    private const FATAL = E_ERROR | E_PARSE | E_CORE_ERROR | E_COMPILE_ERROR | E_USER_ERROR | E_RECOVERABLE_ERROR;

    public static function error(string $message, array $context = []): void
    {
        $line = $message;
        if ($context !== []) {
            $flags = JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR;
            $line .= ' ' . json_encode($context, $flags);
        }
        // One entry per line, so log content cannot forge extra entries.
        $line = mb_strcut(str_replace(["\r", "\n"], ' ', $line), 0, self::MAX_LINE);

        // Only the action is logged, never the full URL: it may contain a token.
        $action = preg_replace('/[^a-z_]/', '', substr((string) ($_GET['action'] ?? ''), 0, 30));
        $entry = sprintf("[%s] %s action=%s %s\n", date('Y-m-d H:i:s'), client_ip(), $action ?: '-', $line);

        $file = LOGS_DIR . '/errors-' . date('Y-m') . '.log';
        $isNew = !is_file($file);
        if ((!is_dir(LOGS_DIR) && !@mkdir(LOGS_DIR, 0755, true) && !is_dir(LOGS_DIR))
            || @file_put_contents($file, $entry, FILE_APPEND | LOCK_EX) === false) {
            error_log('[panigiria-app] ' . rtrim($entry)); // logs/ is not writable
            return;
        }
        if ($isNew) {
            self::prune();
        }
    }

    /**
     * Logs fatal errors (e.g. out of memory), which never reach a catch block.
     */
    public static function registerFatalHandler(): void
    {
        register_shutdown_function(static function (): void {
            $e = error_get_last();
            if ($e !== null && ($e['type'] & self::FATAL) !== 0) {
                self::error('FATAL ' . $e['message'], ['at' => basename($e['file']) . ':' . $e['line']]);
            }
        });
    }

    private static function prune(): void
    {
        $files = glob(LOGS_DIR . '/errors-*.log') ?: [];
        sort($files);
        foreach (array_slice($files, 0, -max(1, (int) cfg('log_months', 6))) as $old) {
            @unlink($old);
        }
    }
}
