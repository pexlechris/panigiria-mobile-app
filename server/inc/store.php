<?php
declare(strict_types=1);

/**
 * JSON storage: one file per year (data/events-YYYY.json), keyed by the event date.
 * All writes go through a global file lock; every write keeps a timestamped backup.
 */
final class Store
{
    private const MAX_EXTRA_IMAGES = 20;

    private static function file(int $year): string
    {
        return DATA_DIR . "/events-$year.json";
    }

    /** @return int[] */
    public static function years(): array
    {
        $years = [];
        foreach (glob(DATA_DIR . '/events-*.json') ?: [] as $file) {
            if (preg_match('/events-(\d{4})\.json$/', $file, $m)) {
                $years[] = (int) $m[1];
            }
        }
        sort($years);
        return $years;
    }

    public static function read(int $year): array
    {
        $file = self::file($year);
        if (!is_file($file)) {
            return [];
        }
        $data = json_decode((string) file_get_contents($file), true);
        if (!is_array($data)) {
            throw new ApiError(500, "Το αρχείο events-$year.json είναι κατεστραμμένο", 'corrupt_data');
        }
        return array_values($data['events'] ?? []);
    }

    private static function write(int $year, array $events): void
    {
        usort($events, static fn(array $a, array $b): int =>
            [$a['date'] ?? '', $a['time'] ?? ''] <=> [$b['date'] ?? '', $b['time'] ?? '']);

        $file = self::file($year);
        if (is_file($file)) {
            self::backup($year, $file);
        }

        $json = json_encode(
            ['year' => $year, 'updated_at' => now_iso(), 'events' => array_values($events)],
            JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_PRETTY_PRINT
        );
        if ($json === false) {
            throw new ApiError(500, 'Αδυναμία αποθήκευσης δεδομένων', 'encode_error');
        }
        atomic_write($file, $json);
    }

    private static function backup(int $year, string $file): void
    {
        $dir = DATA_DIR . '/backups';
        if (!is_dir($dir)) {
            @mkdir($dir, 0755, true);
        }
        @copy($file, sprintf('%s/events-%d-%s.json', $dir, $year, date('Ymd-His')));

        $keep = max(1, (int) cfg('backups_per_year', 30));
        $all = glob("$dir/events-$year-*.json") ?: [];
        sort($all);
        foreach (array_slice($all, 0, max(0, count($all) - $keep)) as $old) {
            @unlink($old);
        }
    }

    /**
     * Runs $fn while holding an exclusive lock, so concurrent requests cannot corrupt the files.
     */
    public static function locked(callable $fn): mixed
    {
        if (!is_dir(DATA_DIR)) {
            @mkdir(DATA_DIR, 0755, true);
        }
        $lock = fopen(DATA_DIR . '/.lock', 'c');
        if ($lock === false || !flock($lock, LOCK_EX)) {
            throw new ApiError(500, 'Αδυναμία κλειδώματος δεδομένων', 'lock_error');
        }
        try {
            return $fn();
        } finally {
            flock($lock, LOCK_UN);
            fclose($lock);
        }
    }

    /** @return array{0:int,1:int,2:array}|null [year, index, event] */
    public static function find(string $id): ?array
    {
        foreach (array_reverse(self::years()) as $year) {
            foreach (self::read($year) as $i => $event) {
                if (($event['id'] ?? '') === $id) {
                    return [$year, $i, $event];
                }
            }
        }
        return null;
    }

    /**
     * Event lookup for public share links (no token). Only long random ids qualify,
     * so a share link exposes exactly one event and other ids cannot be guessed.
     * Private notes and private images are never included, and a private event is not found at all.
     */
    public static function findPublic(string $id): ?array
    {
        // Some chat apps glue the share text onto the link ("?e=ID Title ..."): keep only the id.
        if (preg_match('/^[A-Za-z0-9-]{8,64}/', trim($id), $m)) {
            $id = $m[0];
        }
        if (!valid_id($id) || strlen($id) < 20) {
            return null;
        }
        $found = self::find($id);
        return $found === null ? null : self::present($found[2], false);
    }

    /** Whether the caller may see the event (and its images) at all: private events are only for admins. */
    public static function canSee(array $event, bool $isAdmin): bool
    {
        return $isAdmin || empty($event['private']);
    }

    /**
     * The event as it may be sent to a client, or null when the caller may not see it.
     * Everything that leaves the server must go through here: private events, private notes and
     * private images are included only for admins. Only admins get the "private" flags.
     */
    public static function present(array $event, bool $isAdmin): ?array
    {
        if (!self::canSee($event, $isAdmin)) {
            return null;
        }
        $event['private'] = !empty($event['private']); // missing in events saved by older versions
        $extras = [];
        foreach ($event['extra_images'] ?? [] as $img) {
            $private = ($img['private'] ?? true) !== false; // unknown means private
            if ($private && !$isAdmin) {
                continue;
            }
            $extras[] = ['id' => $img['id']] + ($isAdmin ? ['private' => $private] : []);
        }
        $event['extra_images'] = $extras;
        if (!$isAdmin) {
            unset($event['private_notes'], $event['private']);
        }
        return $event;
    }

    /**
     * Relative file path of an extra image, or null when it does not exist or the caller may not see it.
     */
    public static function extraImagePath(string $eventId, string $imageId, bool $isAdmin): ?string
    {
        if (!valid_id($eventId) || !valid_id($imageId)) {
            return null;
        }
        $event = self::find($eventId)[2] ?? null;
        if ($event === null || !self::canSee($event, $isAdmin)) {
            return null;
        }
        foreach ($event['extra_images'] ?? [] as $img) {
            if ($img['id'] === $imageId) {
                return $isAdmin || ($img['private'] ?? true) === false ? $img['path'] : null;
            }
        }
        return null;
    }

    /**
     * Adds one extra image to an existing event. Idempotent by client-generated image id,
     * so a retried upload never creates a duplicate.
     */
    public static function addExtraImage(string $eventId, string $imageId, bool $private, string $webpBytes): array
    {
        if (!valid_id($eventId) || !valid_id($imageId)) {
            throw new ApiError(400, 'Μη έγκυρο id', 'invalid_id');
        }
        return self::locked(static function () use ($eventId, $imageId, $private, $webpBytes): array {
            $found = self::find($eventId);
            if ($found === null) {
                throw new ApiError(404, 'Η εκδήλωση δεν βρέθηκε', 'not_found');
            }
            [$year, $index, $event] = $found;
            $extras = $event['extra_images'] ?? [];
            $existing = array_search($imageId, array_column($extras, 'id'), true);
            if ($existing !== false) {
                $extras[$existing]['private'] = $private;
            } else {
                if (count($extras) >= self::MAX_EXTRA_IMAGES) {
                    throw new ApiError(400, 'Επιτρέπονται μέχρι ' . self::MAX_EXTRA_IMAGES . ' επιπλέον εικόνες ανά εκδήλωση', 'too_many_images');
                }
                $extras[] = [
                    'id'      => $imageId,
                    'path'    => null,
                    'private' => $private,
                ];
            }
            $extras = Images::nameExtras($extras, $event['date'], $event['title']);
            if ($existing === false) {
                atomic_write(Images::abs($extras[array_key_last($extras)]['path']), $webpBytes);
            }
            $event['extra_images'] = $extras;
            $event['updated_at'] = now_iso();

            $list = self::read($year);
            $list[$index] = $event;
            self::write($year, $list);
            return $event;
        });
    }

    /** Whether another event uses the same poster file (one poster with several dates). */
    private static function posterIsShared(string $path, string $exceptId): bool
    {
        foreach (self::years() as $year) {
            foreach (self::read($year) as $event) {
                if (($event['image'] ?? null) === $path && ($event['id'] ?? '') !== $exceptId) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Deletes the poster file of an event, unless another event still uses it. */
    private static function releasePoster(?string $path, string $eventId): void
    {
        if ($path !== null && $path !== '' && !self::posterIsShared($path, $eventId)) {
            Images::delete($path);
        }
    }

    /**
     * Creates or updates an event (idempotent by client-generated id).
     * Moves the event between year files and renames its image when date/title change
     * (a poster shared with other events keeps its name).
     * Optional input: "image_from" (event id) makes this event use the same poster file as that event.
     * Optional input: "private" (bool, the whole event), "private_notes", "extra_remove" (image ids)
     * and "extra_private" (image id => bool).
     * Whatever is not sent stays as it is, so older app versions cannot erase it.
     */
    public static function save(array $input, ?string $webpBytes, bool $removeImage): array
    {
        $id = $input['id'] ?? null;
        if (!valid_id($id)) {
            throw new ApiError(400, 'Μη έγκυρο id', 'invalid_id');
        }
        $fields = normalize_fields($input);
        if ($fields['date'] === null) {
            throw new ApiError(400, 'Η ημερομηνία είναι υποχρεωτική (YYYY-MM-DD)', 'invalid_date');
        }
        $fields['title'] ??= $fields['location'] !== null ? 'Εκδήλωση · ' . $fields['location'] : 'Εκδήλωση';
        $source = in_array($input['source'] ?? '', ['ai', 'manual'], true) ? $input['source'] : 'manual';
        $imageFrom = $input['image_from'] ?? null;
        if ($imageFrom !== null && (!valid_id($imageFrom) || $imageFrom === $id)) {
            throw new ApiError(400, 'Μη έγκυρο id', 'invalid_id');
        }
        $extraRemove = is_array($input['extra_remove'] ?? null) ? $input['extra_remove'] : [];
        $extraPrivate = is_array($input['extra_private'] ?? null) ? $input['extra_private'] : [];

        return self::locked(static function () use ($id, $input, $fields, $source, $webpBytes, $removeImage, $imageFrom, $extraRemove, $extraPrivate): array {
            $found = self::find($id);
            $old = $found[2] ?? null;
            $now = now_iso();

            $sharedPoster = null;
            if ($imageFrom !== null) {
                $posterEvent = self::find($imageFrom)[2] ?? null;
                if ($posterEvent === null) {
                    throw new ApiError(404, 'Η εκδήλωση με την αφίσα δεν βρέθηκε', 'not_found');
                }
                $sharedPoster = $posterEvent['image'] ?? null;
            }

            $extras = [];
            $removedPaths = [];
            foreach ($old['extra_images'] ?? [] as $img) {
                if (in_array($img['id'], $extraRemove, true)) {
                    $removedPaths[] = $img['path'];
                    continue;
                }
                if (is_bool($extraPrivate[$img['id']] ?? null)) {
                    $img['private'] = $extraPrivate[$img['id']];
                }
                $extras[] = $img;
            }

            $event = ['id' => $id] + $fields + [
                'private'       => is_bool($input['private'] ?? null) ? $input['private'] : !empty($old['private']),
                'private_notes' => array_key_exists('private_notes', $input)
                    ? clean_str($input['private_notes'], 5000)
                    : ($old['private_notes'] ?? null),
                'image'         => $old['image'] ?? null,
                'extra_images'  => Images::nameExtras($extras, $fields['date'], $fields['title']),
                'source'        => $old['source'] ?? $source,
                'created_at'    => $old['created_at'] ?? $now,
                'updated_at'    => $now,
            ];

            if ($removeImage && $event['image'] !== null) {
                self::releasePoster($event['image'], $id);
                $event['image'] = null;
            }
            if ($webpBytes !== null) {
                self::releasePoster($event['image'], $id);
                $event['image'] = Images::store($webpBytes, $event['date'], $event['title']);
            } elseif ($sharedPoster !== null) {
                if ($event['image'] !== $sharedPoster) {
                    self::releasePoster($event['image'], $id);
                    $event['image'] = $sharedPoster;
                }
            } elseif ($event['image'] !== null && $old !== null
                && ($old['date'] !== $event['date'] || $old['title'] !== $event['title'])
                && !self::posterIsShared($event['image'], $id)) {
                $event['image'] = Images::move($event['image'], $event['date'], $event['title']);
            }

            $newYear = (int) substr($event['date'], 0, 4);
            if ($found !== null) {
                [$oldYear, $index] = $found;
                $list = self::read($oldYear);
                array_splice($list, $index, 1);
                if ($oldYear !== $newYear) {
                    self::write($oldYear, $list);
                    $list = self::read($newYear);
                }
            } else {
                $list = self::read($newYear);
            }
            $list[] = $event;
            self::write($newYear, $list);
            foreach ($removedPaths as $path) {
                Images::delete($path);
            }

            return $event;
        });
    }

    public static function delete(string $id): bool
    {
        if (!valid_id($id)) {
            throw new ApiError(400, 'Μη έγκυρο id', 'invalid_id');
        }
        return self::locked(static function () use ($id): bool {
            $found = self::find($id);
            if ($found === null) {
                return false;
            }
            [$year, $index, $event] = $found;
            $list = self::read($year);
            array_splice($list, $index, 1);
            self::write($year, $list);
            self::releasePoster($event['image'] ?? null, $id);
            foreach ($event['extra_images'] ?? [] as $img) {
                Images::delete($img['path']);
            }
            return true;
        });
    }
}
