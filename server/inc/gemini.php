<?php
declare(strict_types=1);

/**
 * Extracts event fields from a poster/screenshot using the Gemini API.
 * The API key lives only in inc/config.php; the app never sees it.
 *
 * The model returns day/month/year separately and the year only when it is printed on the
 * poster; the missing year is resolved here (models are unreliable at guessing it).
 */
final class Gemini
{
    private const ENDPOINT = 'https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent';
    private const DEFAULT_MODELS = ['gemini-3.5-flash-lite', 'gemini-3.5-flash'];
    private const PER_MODEL_TIMEOUT = 40; // seconds
    private const MAX_DATES = 31; // per poster

    public static function isConfigured(): bool
    {
        return trim((string) cfg('gemini_api_key', '')) !== '';
    }

    /**
     * @return array[] One set of event fields per date on the poster, sorted by date. Never empty:
     *                 without any date there is one entry whose "date" is null.
     */
    public static function extract(string $webpBytes): array
    {
        if (!self::isConfigured()) {
            throw new ApiError(501, 'Δεν έχει ρυθμιστεί AI (Gemini API key) στον server', 'ai_not_configured');
        }
        @set_time_limit(150);

        $models = (array) cfg('gemini_models', self::DEFAULT_MODELS);
        $body = self::requestBody($webpBytes);
        $lastError = null;

        // Try the fast model first; fall back to the next one only on overload/timeouts.
        foreach ($models as $model) {
            try {
                $parsed = self::call((string) $model, $body);
                return self::toOccurrences($parsed);
            } catch (ApiError $e) {
                $lastError = $e;
                if (!in_array($e->errorCode, ['ai_rate_limited', 'ai_unavailable', 'ai_overloaded'], true)) {
                    throw $e;
                }
            }
        }
        throw $lastError ?? new ApiError(502, 'Σφάλμα AI', 'ai_error');
    }

    private static function requestBody(string $webpBytes): array
    {
        $str = ['type' => 'STRING', 'nullable' => true];
        $int = ['type' => 'INTEGER', 'nullable' => true];
        $fields = ['title', 'dates', 'time', 'location', 'price', 'artists', 'phone', 'notes'];
        $dateProperties = [
            'day' => $int, 'month' => $int, 'year' => $int,
            'end_day' => $int, 'end_month' => $int, 'end_year' => $int,
            'time' => $str, 'location' => $str, 'artists' => $str,
        ];

        return [
            'contents' => [[
                'role'  => 'user',
                'parts' => [
                    ['inline_data' => ['mime_type' => 'image/webp', 'data' => base64_encode($webpBytes)]],
                    ['text' => self::prompt()],
                ],
            ]],
            'generationConfig' => [
                'temperature'      => 0,
                'responseMimeType' => 'application/json',
                'responseSchema'   => [
                    'type'       => 'OBJECT',
                    'properties' => [
                        'title' => $str,
                        'dates' => [
                            'type'  => 'ARRAY',
                            'items' => [
                                'type'       => 'OBJECT',
                                'properties' => $dateProperties,
                                'required'   => array_keys($dateProperties),
                            ],
                        ],
                        'time' => $str, 'location' => $str, 'price' => $str, 'artists' => $str, 'phone' => $str, 'notes' => $str,
                    ],
                    'required' => $fields,
                ],
                'thinkingConfig' => ['thinkingLevel' => (string) cfg('gemini_thinking', 'low')],
            ],
        ];
    }

    private static function call(string $model, array $body): array
    {
        $ch = curl_init(sprintf(self::ENDPOINT, rawurlencode($model)));
        curl_setopt_array($ch, [
            CURLOPT_POST           => true,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CONNECTTIMEOUT => 10,
            CURLOPT_TIMEOUT        => self::PER_MODEL_TIMEOUT,
            CURLOPT_HTTPHEADER     => [
                'Content-Type: application/json',
                'x-goog-api-key: ' . trim((string) cfg('gemini_api_key')),
            ],
            CURLOPT_POSTFIELDS     => json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES),
        ]);
        $response = curl_exec($ch);
        $status = (int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
        $curlError = curl_error($ch);
        $seconds = round((float) curl_getinfo($ch, CURLINFO_TOTAL_TIME), 1);
        curl_close($ch);

        // Log every failed attempt, even when the next model succeeds.
        if ($response === false || $status !== 200) {
            Logger::error("Gemini $model failed", [
                'http'     => $status,
                'seconds'  => $seconds,
                'curl'     => $curlError,
                'response' => substr((string) $response, 0, 1000),
            ]);
        }

        if ($response === false) {
            throw new ApiError(502, "Το AI δεν απάντησε ($model): $curlError", 'ai_unavailable');
        }
        if ($status === 429) {
            throw new ApiError(503, 'Το AI έφτασε το όριο δωρεάν χρήσης — θα ξαναδοκιμάσει αργότερα', 'ai_rate_limited');
        }
        if ($status === 503 || $status === 500) {
            throw new ApiError(503, 'Το AI έχει υψηλή ζήτηση — θα ξαναδοκιμάσει αργότερα', 'ai_overloaded');
        }
        if ($status !== 200) {
            $apiMessage = json_decode((string) $response, true)['error']['message'] ?? '';
            throw new ApiError(502, trim("Σφάλμα AI (HTTP $status) $apiMessage"), 'ai_error');
        }

        $data = json_decode((string) $response, true);
        $text = '';
        foreach ($data['candidates'][0]['content']['parts'] ?? [] as $part) {
            if (empty($part['thought']) && isset($part['text'])) {
                $text .= $part['text'];
            }
        }
        $parsed = json_decode(trim($text), true);
        if (!is_array($parsed)) {
            throw new ApiError(422, 'Το AI δεν επέστρεψε αποτέλεσμα για αυτή την εικόνα', 'ai_no_result');
        }
        return $parsed;
    }

    /** One set of fields per date; time, location and artists of a specific date win over the common ones. */
    private static function toOccurrences(array $parsed): array
    {
        $result = [];
        foreach (self::expandDates((array) ($parsed['dates'] ?? [])) as $date => $entry) {
            $fields = ['date' => $date] + $parsed;
            foreach (['time', 'location', 'artists'] as $key) {
                $fields[$key] = clean_str($entry[$key] ?? null, 500) ?? ($parsed[$key] ?? null);
            }
            $result[] = normalize_fields($fields);
        }
        return $result !== [] ? $result : [normalize_fields(['date' => null] + $parsed)];
    }

    /**
     * Turns the listed dates and ranges into single days: YYYY-MM-DD => the entry it came from, sorted.
     */
    private static function expandDates(array $entries): array
    {
        $ranges = [];
        foreach ($entries as $entry) {
            if (!is_array($entry)) {
                continue;
            }
            $month = $entry['month'] ?? null;
            $year = $entry['year'] ?? null;
            $start = self::resolveDate($entry['day'] ?? null, $month, $year);
            if ($start === null) {
                continue;
            }
            $endYear = $entry['end_year'] ?? null;
            $end = self::resolveDate($entry['end_day'] ?? null, $entry['end_month'] ?? $month, $endYear ?? $year) ?? $start;
            if ($end < $start) {
                // The range crosses New Year, or it has already started and the missing year was resolved to the next one.
                if ($year !== null && $endYear === null) {
                    $end = self::shift($end, '+1 year');
                } else {
                    $start = self::shift($start, '-1 year');
                }
            }
            $ranges[] = ['start' => $start, 'end' => $end, 'guessed' => $year === null && $endYear === null, 'entry' => $entry];
        }
        if ($ranges === []) {
            return [];
        }

        // A missing year is resolved per date, so the first nights of a festival that is already running
        // may land on next year: bring them back next to the other dates.
        $earliest = min(array_column($ranges, 'start'));
        $dates = [];
        foreach ($ranges as $range) {
            if ($range['guessed'] && $range['start'] !== $earliest
                && self::shift($range['start'], '-1 year') >= self::shift($earliest, '-60 days')) {
                $range['start'] = self::shift($range['start'], '-1 year');
                $range['end'] = self::shift($range['end'], '-1 year');
            }
            $day = $range['start'];
            for ($i = 0; $i < self::MAX_DATES && $day <= $range['end']; $i++) {
                $dates[$day] ??= $range['entry'];
                $day = self::shift($day, '+1 day');
            }
        }
        ksort($dates);
        return array_slice($dates, 0, self::MAX_DATES, true);
    }

    private static function shift(string $date, string $by): string
    {
        return (new DateTimeImmutable($date))->modify($by)->format('Y-m-d');
    }

    /**
     * Builds YYYY-MM-DD. Without a printed year, picks the first occurrence that is
     * not more than 7 days in the past (e.g. in December, "25 July" means next July).
     */
    public static function resolveDate(mixed $day, mixed $month, mixed $year): ?string
    {
        $d = is_numeric($day) ? (int) $day : 0;
        $m = is_numeric($month) ? (int) $month : 0;
        if ($d < 1 || $m < 1 || $m > 12) {
            return null;
        }
        if (is_numeric($year) && (int) $year >= 2000 && (int) $year <= 2100) {
            return checkdate($m, $d, (int) $year) ? sprintf('%04d-%02d-%02d', (int) $year, $m, $d) : null;
        }

        $threshold = (new DateTimeImmutable('today'))->modify('-7 days')->format('Y-m-d');
        $y = (int) date('Y') - 1; // early in January, "30 December" is last year's
        for ($i = 0; $i < 9; $i++, $y++) {
            if (!checkdate($m, $d, $y)) {
                continue; // 29 Feb on non-leap years
            }
            $candidate = sprintf('%04d-%02d-%02d', $y, $m, $d);
            if ($candidate >= $threshold) {
                return $candidate;
            }
        }
        return null;
    }

    private static function prompt(): string
    {
        return <<<TXT
You read posters and screenshots of Greek live events (panigyria / village festivals, concerts, live music nights).

Extract the event details. Use null when a value is not present; never invent data.
- title: short event title in the poster's language, e.g. "Πανηγύρι Αγίας Παρασκευής" or "<main artist> live". Prefer the festival/saint name if present.
- dates: EVERY date on which the event takes place, one entry per date. Ignore dates that are not event dates (e.g. booking deadlines). Empty list if there is none.
  - day, month: the date as numbers. "29 & 30 Ιανουαρίου" = two entries, 29/1 and 30/1.
  - end_day, end_month, end_year: ONLY for a range of consecutive days, its last day: "25-28 Ιουλίου" or "από 25 έως 28/7" = ONE entry with day 25, month 7, end_day 28, end_month 7. Otherwise null.
  - year: ONLY if the year is printed on the poster; otherwise null. Do not guess the year. A year printed once applies to all the dates.
  - time, location, artists: ONLY if the poster gives a different value for this specific date; otherwise null.
- time: start time as HH:MM (24-hour), common to all dates. "9 το βράδυ" = 21:00.
- location: venue and village/town, common to all dates, e.g. "Πλατεία Αγίου Νικολάου, Λεωνίδιο".
- price: entry or booking price exactly as written, e.g. "15€ / άτομο", "Ελεύθερη είσοδος", "Κράτηση τραπεζιού 40€".
- artists: performers, comma-separated. If each date has its own performers, put them in dates and use null here.
- phone: reservation phone number(s), comma-separated.
- notes: other useful info (menu, organizer), short. Do not list the dates here.
Keep all text values in the original language of the poster (usually Greek). Copy names exactly as printed.
TXT;
    }
}
