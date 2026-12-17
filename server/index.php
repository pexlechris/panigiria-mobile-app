<?php
declare(strict_types=1);

/*
 * Web viewer.
 *  - index.php              -> login with token (or #token=... / ?token=... link), full timeline
 *  - index.php?e=EVENT_ID   -> public page of one event (no token), with link previews for chat apps
 * Data for the timeline is fetched by assets/viewer.js from api.php with the token.
 */
require __DIR__ . '/inc/bootstrap.php';

$siteName = (string) cfg('site_name', 'Πανηγύρια');
$assetVersion = (string) @filemtime(__DIR__ . '/assets/viewer.js') . '-' . (string) @filemtime(__DIR__ . '/assets/viewer.css');

$isShare = isset($_GET['e']);
$shared = null;
if ($isShare && config_array() !== null) {
    try {
        $shared = Store::findPublic((string) $_GET['e']);
    } catch (Throwable) {
        $shared = null;
    }
}

$pageTitle = $siteName;
$description = '';
$ogImage = null;
if ($shared !== null) {
    $pageTitle = ($shared['title'] ?? 'Εκδήλωση') . ' · ' . $siteName;
    $description = implode(' · ', array_filter([
        greek_date((string) $shared['date']),
        $shared['time'] ?? null,
        $shared['location'] ?? null,
        $shared['price'] ?? null,
    ]));
    if (!empty($shared['image'])) {
        $ogImage = base_url() . 'api.php?' . http_build_query([
            'action' => 'public_image',
            'id'     => $shared['id'],
            'v'      => $shared['updated_at'] ?? '',
        ]);
    }
}

header("Content-Security-Policy: default-src 'self'; img-src 'self' blob: data:; style-src 'self'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
header('X-Frame-Options: DENY');
header('Referrer-Policy: no-referrer');
header('Cache-Control: no-store');

$e = static fn(?string $s): string => htmlspecialchars((string) $s, ENT_QUOTES, 'UTF-8');
?><!DOCTYPE html>
<html lang="el">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
    <meta name="robots" content="noindex, nofollow">
    <meta name="theme-color" content="#8f2d22">
    <title><?= $e($pageTitle) ?></title>
<?php if ($shared !== null): ?>
    <meta name="description" content="<?= $e($description) ?>">
    <meta property="og:type" content="website">
    <meta property="og:site_name" content="<?= $e($siteName) ?>">
    <meta property="og:title" content="<?= $e($shared['title'] ?? 'Εκδήλωση') ?>">
    <meta property="og:description" content="<?= $e($description) ?>">
<?php if ($ogImage !== null): ?>
    <meta property="og:image" content="<?= $e($ogImage) ?>">
    <meta name="twitter:card" content="summary_large_image">
<?php endif; ?>
<?php endif; ?>
    <link rel="stylesheet" href="assets/viewer.css?v=<?= $e($assetVersion) ?>">
</head>
<body>
<header class="topbar">
    <h1><a href="./" class="home-link"><?= $e($siteName) ?></a></h1>
    <button id="logout" class="link-btn" hidden>Αποσύνδεση</button>
</header>

<main>
    <section id="login" class="card login" hidden>
        <h2>Σύνδεση</h2>
        <p>Βάλε το token σου για να δεις τις εκδηλώσεις.</p>
        <form id="login-form">
            <input id="token" type="password" autocomplete="current-password" placeholder="Token" required>
            <button type="submit" class="btn">Σύνδεση</button>
        </form>
        <p id="login-error" class="error" hidden></p>
    </section>

    <section id="app" hidden>
        <nav class="tabs">
            <button class="tab active" data-view="upcoming">Προσεχώς</button>
            <button class="tab" data-view="past">Περασμένα</button>
        </nav>
        <p id="status" class="status"></p>
        <div id="list"></div>
    </section>

    <section id="shared" hidden></section>
</main>

<div id="poster" class="poster" hidden>
    <div class="poster-frame">
        <img id="poster-img" alt="Αφίσα">
        <div id="poster-loading" class="poster-loading">Φόρτωση…</div>
        <button id="poster-close" class="poster-close" aria-label="Κλείσιμο">✕</button>
    </div>
</div>

<?php if ($isShare): ?>
<script id="shared-event" type="application/json"><?= json_encode($shared, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_HEX_TAG | JSON_HEX_AMP | JSON_HEX_APOS | JSON_HEX_QUOT) ?></script>
<?php endif; ?>
<script src="assets/viewer.js?v=<?= $e($assetVersion) ?>"></script>
</body>
</html>
