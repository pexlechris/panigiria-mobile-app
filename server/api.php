<?php
declare(strict_types=1);

require __DIR__ . '/inc/bootstrap.php';

/*
 * Endpoints (all require the X-Token header):
 *   GET  ?action=ping                 -> connection check, returns role/label
 *   GET  ?action=years                -> years that have data
 *   GET  ?action=events&year=YYYY     -> events of a year
 *   GET  ?action=image&id=EVENT_ID    -> poster (WebP)
 *   GET  ?action=extra_image&id=EVENT_ID&img=IMAGE_ID        -> extra image (private ones: admin only)
 *   GET  ?action=public_event&id=ID   -> one event, NO token (share links)
 *   GET  ?action=public_image&id=ID   -> its poster, NO token (share links)
 *   GET  ?action=public_extra_image&id=EVENT_ID&img=IMAGE_ID -> public extra image, NO token
 *   POST ?action=analyze   [admin]    -> multipart "image" -> AI-extracted "fields" (first date)
 *                                         and "more" (same fields, one entry for every other date on the poster)
 *   POST ?action=save      [admin]    -> multipart "event" (JSON), optional "image", optional "remove_image=1";
 *                                         "image_from" in the JSON = share the poster file of that event id
 *   POST ?action=add_extra [admin]    -> multipart "id", "img", "private" (0/1), "image"
 *   POST ?action=delete    [admin]    -> form "id"
 *
 * Private events, private notes and private images are sent only to admins (see Store::present).
 */

header('Referrer-Policy: no-referrer');

try {
    if (config_array() === null) {
        throw new ApiError(500, 'Ο server δεν έχει ρυθμιστεί (λείπει το inc/config.php)', 'not_configured');
    }

    $action = (string) ($_GET['action'] ?? '');

    switch ($action) {
        case 'ping':
            $auth = require_auth('viewer');
            json_out([
                'ok'          => true,
                'api_version' => API_VERSION,
                'role'        => $auth['role'],
                'label'       => $auth['label'],
                'site_name'   => (string) cfg('site_name', 'Πανηγύρια'),
                'ai'          => Gemini::isConfigured(),
            ]);

        case 'years':
            require_auth('viewer');
            json_out(['ok' => true, 'years' => Store::years()]);

        case 'events':
            $isAdmin = require_auth('viewer')['role'] === 'admin';
            $year = (int) ($_GET['year'] ?? date('Y'));
            if ($year < 2000 || $year > 2100) {
                throw new ApiError(400, 'Μη έγκυρη χρονιά', 'invalid_year');
            }
            $events = array_map(static fn(array $ev): ?array => Store::present($ev, $isAdmin), Store::read($year));
            // Drop the private events hidden from viewers; array_values keeps it a JSON list.
            $events = array_values(array_filter($events, static fn(?array $ev): bool => $ev !== null));
            json_out(['ok' => true, 'year' => $year, 'events' => $events]);

        case 'image':
            $isAdmin = require_auth('viewer')['role'] === 'admin';
            $id = (string) ($_GET['id'] ?? '');
            if (!valid_id($id)) {
                throw new ApiError(400, 'Μη έγκυρο id', 'invalid_id');
            }
            $found = Store::find($id);
            if ($found === null || empty($found[2]['image']) || !Store::canSee($found[2], $isAdmin)) {
                throw new ApiError(404, 'Η εικόνα δεν βρέθηκε', 'not_found');
            }
            Images::serve($found[2]['image']);

        case 'extra_image':
            $isAdmin = require_auth('viewer')['role'] === 'admin';
            $path = Store::extraImagePath((string) ($_GET['id'] ?? ''), (string) ($_GET['img'] ?? ''), $isAdmin);
            if ($path === null) {
                throw new ApiError(404, 'Η εικόνα δεν βρέθηκε', 'not_found');
            }
            Images::serve($path);

        // Public share links: one event (and its poster) by its random id, no token.
        case 'public_event':
            $event = Store::findPublic((string) ($_GET['id'] ?? ''));
            if ($event === null) {
                throw new ApiError(404, 'Η εκδήλωση δεν βρέθηκε', 'not_found');
            }
            json_out(['ok' => true, 'event' => $event]);

        case 'public_image':
            $event = Store::findPublic((string) ($_GET['id'] ?? ''));
            if ($event === null || empty($event['image'])) {
                throw new ApiError(404, 'Η εικόνα δεν βρέθηκε', 'not_found');
            }
            Images::serve($event['image']);

        case 'public_extra_image':
            $event = Store::findPublic((string) ($_GET['id'] ?? ''));
            $path = $event === null ? null : Store::extraImagePath($event['id'], (string) ($_GET['img'] ?? ''), false);
            if ($path === null) {
                throw new ApiError(404, 'Η εικόνα δεν βρέθηκε', 'not_found');
            }
            Images::serve($path);

        case 'analyze':
            require_method('POST');
            require_auth('admin');
            $webp = Images::fromUpload('image');
            if ($webp === null) {
                throw new ApiError(400, 'Δεν στάλθηκε εικόνα', 'no_image');
            }
            $occurrences = Gemini::extract($webp);
            json_out(['ok' => true, 'fields' => $occurrences[0], 'more' => array_slice($occurrences, 1)]);

        case 'save':
            require_method('POST');
            require_auth('admin');
            $input = json_decode((string) ($_POST['event'] ?? ''), true);
            if (!is_array($input)) {
                throw new ApiError(400, 'Λείπουν τα στοιχεία της εκδήλωσης', 'invalid_event');
            }
            $webp = Images::fromUpload('image');
            $event = Store::save($input, $webp, ($_POST['remove_image'] ?? '') === '1');
            json_out(['ok' => true, 'event' => Store::present($event, true)]);

        case 'add_extra':
            require_method('POST');
            require_auth('admin');
            $webp = Images::fromUpload('image');
            if ($webp === null) {
                throw new ApiError(400, 'Δεν στάλθηκε εικόνα', 'no_image');
            }
            // Private unless explicitly sent as public.
            $private = ($_POST['private'] ?? '1') !== '0';
            $event = Store::addExtraImage((string) ($_POST['id'] ?? ''), (string) ($_POST['img'] ?? ''), $private, $webp);
            json_out(['ok' => true, 'event' => Store::present($event, true)]);

        case 'delete':
            require_method('POST');
            require_auth('admin');
            $deleted = Store::delete((string) ($_POST['id'] ?? ''));
            json_out(['ok' => true, 'deleted' => $deleted]);

        default:
            throw new ApiError(404, 'Άγνωστη ενέργεια', 'unknown_action');
    }
} catch (ApiError $e) {
    if ($e->status >= 500) {
        Logger::error("HTTP $e->status $e->errorCode: " . $e->getMessage());
    }
    json_error($e->status, $e->errorCode, $e->getMessage());
} catch (Throwable $e) {
    Logger::error('HTTP 500 server_error: ' . get_class($e) . ': ' . $e->getMessage(), [
        'at' => basename($e->getFile()) . ':' . $e->getLine(),
    ]);
    json_error(500, 'server_error', 'Σφάλμα server');
}
