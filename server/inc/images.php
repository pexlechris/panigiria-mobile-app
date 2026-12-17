<?php
declare(strict_types=1);

/**
 * Poster images: images/YYYY/MM/YYYY-MM-DD-<slug>_live.webp
 * Extra images:  images/YYYY/MM/YYYY-MM-DD-<slug>_public-<n>-<random>.webp or ..._private-<n>-<random>.webp
 * Every upload is decoded and re-encoded with GD, which drops anything that is not pixel data.
 */
final class Images
{
    private const ALLOWED_MIME = ['image/jpeg', 'image/png', 'image/webp'];
    private const MAX_PIXELS = 50_000_000;

    /**
     * Validates an uploaded file and returns re-encoded WebP bytes. Returns null when no file was sent.
     */
    public static function fromUpload(string $field): ?string
    {
        $file = $_FILES[$field] ?? null;
        if (!is_array($file) || ($file['error'] ?? UPLOAD_ERR_NO_FILE) === UPLOAD_ERR_NO_FILE) {
            return null;
        }
        $error = (int) ($file['error'] ?? UPLOAD_ERR_NO_FILE);
        if ($error === UPLOAD_ERR_INI_SIZE || $error === UPLOAD_ERR_FORM_SIZE) {
            throw new ApiError(413, 'Η εικόνα είναι πολύ μεγάλη', 'too_large');
        }
        if ($error !== UPLOAD_ERR_OK || !is_uploaded_file((string) $file['tmp_name'])) {
            throw new ApiError(400, 'Αποτυχία ανεβάσματος εικόνας', 'upload_error');
        }

        $maxBytes = (int) cfg('max_upload_mb', 15) * 1024 * 1024;
        if ((int) $file['size'] > $maxBytes) {
            throw new ApiError(413, 'Η εικόνα είναι πολύ μεγάλη', 'too_large');
        }

        $tmp = (string) $file['tmp_name'];
        $mime = (new finfo(FILEINFO_MIME_TYPE))->file($tmp);
        if (!in_array($mime, self::ALLOWED_MIME, true)) {
            throw new ApiError(415, 'Μη υποστηριζόμενος τύπος εικόνας', 'bad_type');
        }
        $info = @getimagesize($tmp);
        if ($info === false || $info[0] < 1 || $info[1] < 1) {
            throw new ApiError(400, 'Μη έγκυρη εικόνα', 'bad_image');
        }
        if ($info[0] * $info[1] > self::MAX_PIXELS) {
            throw new ApiError(413, 'Η εικόνα έχει υπερβολικά μεγάλη ανάλυση', 'too_large');
        }

        return self::reencode((string) file_get_contents($tmp));
    }

    private static function reencode(string $bytes): string
    {
        if (!function_exists('imagewebp')) {
            throw new ApiError(500, 'Ο server δεν υποστηρίζει WebP (GD)', 'no_webp');
        }
        $src = @imagecreatefromstring($bytes);
        if ($src === false) {
            throw new ApiError(400, 'Μη έγκυρη εικόνα', 'bad_image');
        }

        $w = imagesx($src);
        $h = imagesy($src);
        $max = max(320, (int) cfg('image_max_side', 1600));
        $scale = min(1.0, $max / max($w, $h));
        $nw = max(1, (int) round($w * $scale));
        $nh = max(1, (int) round($h * $scale));

        $dst = imagecreatetruecolor($nw, $nh);
        imagefill($dst, 0, 0, imagecolorallocate($dst, 255, 255, 255));
        imagecopyresampled($dst, $src, 0, 0, 0, 0, $nw, $nh, $w, $h);
        imagedestroy($src);

        ob_start();
        imagewebp($dst, null, (int) cfg('image_quality', 75));
        $out = (string) ob_get_clean();
        imagedestroy($dst);

        if ($out === '') {
            throw new ApiError(500, 'Αποτυχία μετατροπής σε WebP', 'encode_error');
        }
        return $out;
    }

    public static function relPathFor(string $date, ?string $title): string
    {
        [$y, $m] = explode('-', $date);
        return sprintf('%s/%s/%s-%s_live.webp', $y, $m, $date, slugify($title));
    }

    /**
     * Returns a free relative path, adding -2, -3, ... when the name is already taken.
     */
    private static function uniquePath(string $rel, ?string $ignore = null): string
    {
        $candidate = $rel;
        $i = 2;
        while ($candidate !== $ignore && is_file(self::abs($candidate))) {
            $candidate = preg_replace('/_live\.webp$/', "_live-$i.webp", $rel);
            $i++;
        }
        return $candidate;
    }

    public static function abs(string $rel): string
    {
        if (!preg_match('#^\d{4}/\d{2}/[a-z0-9._-]+\.webp$#', $rel) || str_contains($rel, '..')) {
            throw new ApiError(400, 'Μη έγκυρη διαδρομή εικόνας', 'bad_path');
        }
        return IMAGES_DIR . '/' . $rel;
    }

    public static function store(string $webpBytes, string $date, ?string $title): string
    {
        $rel = self::uniquePath(self::relPathFor($date, $title));
        atomic_write(self::abs($rel), $webpBytes);
        return $rel;
    }

    /**
     * Gives every extra image of an event its proper file name: same date and title prefix as the
     * poster, then public/private with a number. Files whose date, title or privacy changed are renamed.
     * An image with a null path is new: it only gets a path, and the caller writes the file.
     */
    public static function nameExtras(array $extras, string $date, ?string $title): array
    {
        $base = preg_replace('/_live\.webp$/', '', self::relPathFor($date, $title));
        $last = ['public' => 0, 'private' => 0];
        $parsed = [];
        foreach ($extras as $i => $img) {
            $kind = $img['private'] ? 'private' : 'public';
            // Keep the number and the random part, unless the image moved between public and private.
            if (preg_match('/_(public|private)-(\d+)-([0-9a-f]{16})\.webp$/', (string) $img['path'], $m) && $m[1] === $kind) {
                $parsed[$i] = [(int) $m[2], $m[3]];
                $last[$kind] = max($last[$kind], (int) $m[2]);
            }
        }
        foreach ($extras as $i => $img) {
            $kind = $img['private'] ? 'private' : 'public';
            [$number, $random] = $parsed[$i] ?? [++$last[$kind], bin2hex(random_bytes(8))];
            $target = sprintf('%s_%s-%d-%s.webp', $base, $kind, $number, $random);
            if ($img['path'] === null || $img['path'] === $target || self::rename($img['path'], $target)) {
                $extras[$i]['path'] = $target;
            }
        }
        return $extras;
    }

    private static function rename(string $oldRel, string $newRel): bool
    {
        $old = self::abs($oldRel);
        $new = self::abs($newRel);
        if (!is_file($old)) {
            return false;
        }
        if (!is_dir(dirname($new))) {
            @mkdir(dirname($new), 0755, true);
        }
        return @rename($old, $new);
    }

    public static function move(string $oldRel, string $date, ?string $title): ?string
    {
        $oldAbs = self::abs($oldRel);
        if (!is_file($oldAbs)) {
            return null;
        }
        $target = self::relPathFor($date, $title);
        if ($target === $oldRel) {
            return $oldRel;
        }
        $target = self::uniquePath($target, $oldRel);
        $targetAbs = self::abs($target);
        if (!is_dir(dirname($targetAbs))) {
            mkdir(dirname($targetAbs), 0755, true);
        }
        if (!rename($oldAbs, $targetAbs)) {
            return $oldRel;
        }
        return $target;
    }

    public static function delete(string $rel): void
    {
        $abs = self::abs($rel);
        if (is_file($abs)) {
            @unlink($abs);
        }
    }

    /** Never cacheable by proxies: the event or the image may be turned into a private one later. */
    public static function serve(string $rel): never
    {
        $abs = self::abs($rel);
        if (!is_file($abs)) {
            throw new ApiError(404, 'Η εικόνα δεν βρέθηκε', 'not_found');
        }
        $etag = '"' . md5($rel . filemtime($abs) . filesize($abs)) . '"';
        header('ETag: ' . $etag);
        header('Cache-Control: private, max-age=31536000, immutable');
        if (trim((string) ($_SERVER['HTTP_IF_NONE_MATCH'] ?? '')) === $etag) {
            http_response_code(304);
            exit;
        }
        header('Content-Type: image/webp');
        header('Content-Length: ' . filesize($abs));
        header('X-Content-Type-Options: nosniff');
        readfile($abs);
        exit;
    }
}
