-- Historical activation-code audit queries. Do not delete or mutate data with these queries.

-- 1. Same activation code has multiple successful redemption records.
SELECT
    code,
    count(*) AS success_count,
    array_agg(distinct user_id) AS users,
    min(completed_at) AS first_used_at,
    max(completed_at) AS last_used_at,
    sum(coalesce(duration_days, 0)) AS total_added_days
FROM activation_redemptions
WHERE status = 'success'
GROUP BY code
HAVING count(*) > 1;

-- 2. Same activation code was used by multiple users.
SELECT
    code,
    count(distinct user_id) AS user_count,
    array_agg(distinct user_id) AS users,
    array_agg(completed_at ORDER BY completed_at) AS used_times
FROM activation_redemptions
WHERE status = 'success'
GROUP BY code
HAVING count(distinct user_id) > 1;

-- 3. Activation code is still unused but has successful redemption records.
SELECT
    c.code,
    c.status,
    c.duration_days AS code_duration_days,
    r.user_id,
    r.completed_at,
    r.duration_days AS redeemed_days
FROM activation_codes c
JOIN activation_redemptions r ON r.code = c.code
WHERE c.status = 'unused'
  AND r.status = 'success'
ORDER BY c.code, r.completed_at;

-- 4. Successful redemption exists but activation_codes row is not marked used.
SELECT
    r.code,
    c.status AS code_status,
    r.user_id,
    r.completed_at,
    r.duration_days,
    r.request_id
FROM activation_redemptions r
LEFT JOIN activation_codes c ON c.code = r.code
WHERE r.status = 'success'
  AND (c.id IS NULL OR c.status <> 'used')
ORDER BY r.completed_at DESC;

-- 5. Duplicate-use details for historical remediation.
WITH duplicated AS (
    SELECT code
    FROM activation_redemptions
    WHERE status = 'success'
    GROUP BY code
    HAVING count(*) > 1
)
SELECT
    r.code,
    r.user_id,
    r.device_id,
    r.install_id,
    r.completed_at AS used_at,
    r.duration_days AS added_days,
    r.request_id
FROM activation_redemptions r
JOIN duplicated d ON d.code = r.code
WHERE r.status = 'success'
ORDER BY r.code, r.completed_at;

-- 6. Recommended historical containment: review result first, then disable duplicated codes.
-- UPDATE activation_codes
-- SET status = 'disabled'
-- WHERE code IN (
--     SELECT code
--     FROM activation_redemptions
--     WHERE status = 'success'
--     GROUP BY code
--     HAVING count(*) > 1
-- );

-- Note: finding "subscription increased without redemption record" requires a historical
-- subscription ledger. If the old system only stored the final expiry timestamp locally,
-- this cannot be reconstructed reliably from the current database alone.
