-- PostgreSQL migration: globally safe activation-code redemption.
-- Apply on the server database before enabling activation-code redemption in clients.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE OR REPLACE FUNCTION normalize_activation_code(raw_code text)
RETURNS text
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT upper(regexp_replace(trim(coalesce(raw_code, '')), '[[:space:]-]+', '', 'g'));
$$;

CREATE TABLE IF NOT EXISTS activation_codes (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code text NOT NULL UNIQUE,
    status text NOT NULL DEFAULT 'unused'
        CHECK (status IN ('unused', 'used', 'disabled')),
    duration_days integer NOT NULL CHECK (duration_days > 0),
    used_by_user_id text,
    used_by_device_id text,
    used_by_install_id text,
    used_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz,
    CHECK (status <> 'used' OR used_at IS NOT NULL),
    CHECK (code = normalize_activation_code(code))
);

CREATE INDEX IF NOT EXISTS idx_activation_codes_status
    ON activation_codes(status);
CREATE INDEX IF NOT EXISTS idx_activation_codes_used_by_user_id
    ON activation_codes(used_by_user_id);

CREATE TABLE IF NOT EXISTS user_subscriptions (
    user_id text PRIMARY KEY,
    expire_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS activation_redemptions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id text NOT NULL UNIQUE,
    code text NOT NULL,
    user_id text,
    device_id text,
    install_id text,
    status text NOT NULL DEFAULT 'processing'
        CHECK (status IN ('processing', 'success', 'failed')),
    error_code text,
    duration_days integer,
    previous_expire_at timestamptz,
    new_expire_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    completed_at timestamptz
);

CREATE INDEX IF NOT EXISTS idx_activation_redemptions_code
    ON activation_redemptions(code);
CREATE INDEX IF NOT EXISTS idx_activation_redemptions_user_id
    ON activation_redemptions(user_id);
CREATE INDEX IF NOT EXISTS idx_activation_redemptions_status
    ON activation_redemptions(status);

CREATE TABLE IF NOT EXISTS activation_code_rate_limits (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    identity_key text NOT NULL,
    window_start timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 1,
    UNIQUE(identity_key, window_start)
);

CREATE OR REPLACE FUNCTION redeem_activation_code(
    p_code text,
    p_user_id text,
    p_device_id text,
    p_install_id text,
    p_request_id text
)
RETURNS TABLE (
    ok boolean,
    result_code text,
    message text,
    subscription_expire_at timestamptz
)
LANGUAGE plpgsql
AS $$
DECLARE
    v_code text := normalize_activation_code(p_code);
    v_request_id text := trim(coalesce(p_request_id, ''));
    v_duration_days integer;
    v_previous_expire_at timestamptz;
    v_new_expire_at timestamptz;
    v_existing activation_redemptions%ROWTYPE;
    v_failure text;
BEGIN
    IF v_request_id = '' THEN
        RETURN QUERY SELECT false, 'missing_request_id', '请求无效', NULL::timestamptz;
        RETURN;
    END IF;

    IF v_code = '' OR length(v_code) > 64 THEN
        RETURN QUERY SELECT false, 'invalid_code', '激活码无效', NULL::timestamptz;
        RETURN;
    END IF;

    INSERT INTO activation_redemptions(request_id, code, user_id, device_id, install_id, status)
    VALUES (v_request_id, v_code, p_user_id, p_device_id, p_install_id, 'processing')
    ON CONFLICT (request_id) DO NOTHING;

    IF NOT FOUND THEN
        SELECT * INTO v_existing
        FROM activation_redemptions
        WHERE request_id = v_request_id
        FOR UPDATE;

        RETURN QUERY SELECT
            v_existing.status = 'success',
            coalesce(v_existing.error_code, v_existing.status),
            CASE
                WHEN v_existing.status = 'success' THEN '兑换成功'
                WHEN v_existing.error_code = 'used' THEN '激活码已使用'
                WHEN v_existing.error_code = 'expired' THEN '激活码已过期'
                WHEN v_existing.error_code = 'disabled' THEN '激活码已禁用'
                ELSE '激活码无效'
            END,
            v_existing.new_expire_at;
        RETURN;
    END IF;

    UPDATE activation_codes
    SET status = 'used',
        used_by_user_id = p_user_id,
        used_by_device_id = p_device_id,
        used_by_install_id = p_install_id,
        used_at = now()
    WHERE code = v_code
      AND status = 'unused'
      AND (expires_at IS NULL OR expires_at > now())
    RETURNING duration_days INTO v_duration_days;

    IF v_duration_days IS NULL THEN
        SELECT CASE
            WHEN NOT EXISTS (SELECT 1 FROM activation_codes WHERE code = v_code) THEN 'invalid_code'
            WHEN EXISTS (SELECT 1 FROM activation_codes WHERE code = v_code AND status = 'used') THEN 'used'
            WHEN EXISTS (SELECT 1 FROM activation_codes WHERE code = v_code AND status = 'disabled') THEN 'disabled'
            WHEN EXISTS (SELECT 1 FROM activation_codes WHERE code = v_code AND expires_at IS NOT NULL AND expires_at <= now()) THEN 'expired'
            ELSE 'invalid_code'
        END INTO v_failure;

        UPDATE activation_redemptions
        SET status = 'failed', error_code = v_failure, completed_at = now()
        WHERE request_id = v_request_id;

        RETURN QUERY SELECT false, v_failure,
            CASE
                WHEN v_failure = 'used' THEN '激活码已使用'
                WHEN v_failure = 'expired' THEN '激活码已过期'
                WHEN v_failure = 'disabled' THEN '激活码已禁用'
                ELSE '激活码无效'
            END,
            NULL::timestamptz;
        RETURN;
    END IF;

    INSERT INTO user_subscriptions(user_id, expire_at)
    VALUES (p_user_id, NULL)
    ON CONFLICT (user_id) DO NOTHING;

    SELECT expire_at INTO v_previous_expire_at
    FROM user_subscriptions
    WHERE user_id = p_user_id
    FOR UPDATE;

    v_new_expire_at := greatest(coalesce(v_previous_expire_at, now()), now())
        + make_interval(days => v_duration_days);

    UPDATE user_subscriptions
    SET expire_at = v_new_expire_at,
        updated_at = now()
    WHERE user_id = p_user_id;

    UPDATE activation_redemptions
    SET status = 'success',
        error_code = NULL,
        duration_days = v_duration_days,
        previous_expire_at = v_previous_expire_at,
        new_expire_at = v_new_expire_at,
        completed_at = now()
    WHERE request_id = v_request_id;

    RETURN QUERY SELECT true, 'success', '兑换成功', v_new_expire_at;
END;
$$;

