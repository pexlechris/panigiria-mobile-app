<?php
/*
 * Copy this file to inc/config.php and fill in the values.
 *
 * Tokens are stored only as SHA-256 hashes. To create a new token, run one of these:
 *
 * Mac (in Terminal):
 *   T=$(openssl rand -hex 32); echo "TOKEN: $T"; echo "SHA256: $(printf %s "$T" | shasum -a 256 | cut -d' ' -f1)"
 *
 * Windows (in PowerShell, not cmd):
 *   $b=New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); $T=[BitConverter]::ToString($b).Replace('-','').ToLower(); $h=[BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes($T))).Replace('-','').ToLower(); "TOKEN: $T"; "SHA256: $h"
 *
 * Put the TOKEN in the app (Profile tab) and the SHA256 here.
 *
 * Roles:
 *   admin  -> read + add/edit/delete + AI
 *   viewer -> read only (e.g. for friends who only want to see your events)
 */
return [
    'site_name' => 'Πανηγύρια',

    'tokens' => [
        ['label' => 'Owner', 'role' => 'admin', 'sha256' => 'PUT_SHA256_HASH_HERE'],
        // ['label' => 'Friend', 'role' => 'viewer', 'sha256' => '...'],
    ],

    // Free key from https://aistudio.google.com/apikey (leave empty to disable AI).
    'gemini_api_key' => '',
    // Tried in order; the next one is used only when the previous is overloaded or times out.
    'gemini_models'   => ['gemini-3.5-flash-lite', 'gemini-3.5-flash'],
    'gemini_thinking' => 'low',

    'timezone'         => 'Europe/Athens',
    'image_max_side'   => 1600, // px, longest side
    'image_quality'    => 75,   // WebP quality 0-100
    'max_upload_mb'    => 15,
    'backups_per_year' => 30,   // backups kept per year file
    'log_months'       => 6,    // monthly error logs kept in logs/
];
