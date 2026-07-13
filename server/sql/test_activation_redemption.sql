-- Database self-checks for activation redemption. Run on a scratch/staging PostgreSQL DB.
-- The script uses a transaction and rolls back its test data at the end.

BEGIN;

DO $$
DECLARE
    r record;
    first_expire timestamptz;
    second_expire timestamptz;
    success_count integer;
    code_status text;
BEGIN
    INSERT INTO activation_codes(code, status, duration_days, expires_at) VALUES
        ('TESTFIRST', 'unused', 30, now() + interval '1 day'),
        ('TESTSHARED', 'unused', 30, now() + interval '1 day'),
        ('TESTIDEMP', 'unused', 30, now() + interval '1 day'),
        ('TESTEXPIRED', 'unused', 30, now() - interval '1 day'),
        ('TESTDISABLED', 'disabled', 30, NULL),
        ('MIXEDCASE', 'unused', 30, NULL),
        ('FAILROLLBACK', 'unused', 30, NULL);

    SELECT * INTO r FROM redeem_activation_code('TESTFIRST', 'user_a', 'device_a', 'install_a', 'req_first_1');
    IF NOT r.ok THEN RAISE EXCEPTION 'test 1 failed: first redemption should succeed'; END IF;

    SELECT * INTO r FROM redeem_activation_code('TESTFIRST', 'user_a', 'device_a', 'install_a', 'req_first_2');
    IF r.ok OR r.result_code <> 'used' THEN RAISE EXCEPTION 'test 2 failed: second redemption should be used'; END IF;

    SELECT * INTO r FROM redeem_activation_code('TESTSHARED', 'user_b', 'device_b', 'install_b', 'req_shared_1');
    IF NOT r.ok THEN RAISE EXCEPTION 'test 3 failed: one user should redeem shared code first'; END IF;
    SELECT * INTO r FROM redeem_activation_code('TESTSHARED', 'user_c', 'device_c', 'install_c', 'req_shared_2');
    IF r.ok OR r.result_code <> 'used' THEN RAISE EXCEPTION 'test 3 failed: second user should not redeem same code'; END IF;

    SELECT * INTO r FROM redeem_activation_code('TESTIDEMP', 'user_d', 'device_d', 'install_d', 'req_idemp_same');
    IF NOT r.ok THEN RAISE EXCEPTION 'test 4 failed: idempotency first call should succeed'; END IF;
    first_expire := r.subscription_expire_at;
    SELECT * INTO r FROM redeem_activation_code('TESTIDEMP', 'user_d', 'device_d', 'install_d', 'req_idemp_same');
    second_expire := r.subscription_expire_at;
    IF NOT r.ok OR second_expire IS DISTINCT FROM first_expire THEN
        RAISE EXCEPTION 'test 4/6 failed: same request_id should return same result without extending twice';
    END IF;

    SELECT count(*) INTO success_count
    FROM activation_redemptions
    WHERE code = 'TESTIDEMP' AND status = 'success';
    IF success_count <> 1 THEN RAISE EXCEPTION 'test 4/6 failed: duplicate success redemption record'; END IF;

    SELECT * INTO r FROM redeem_activation_code('TESTEXPIRED', 'user_e', 'device_e', 'install_e', 'req_expired');
    IF r.ok OR r.result_code <> 'expired' THEN RAISE EXCEPTION 'test 7 failed: expired code should fail'; END IF;

    SELECT * INTO r FROM redeem_activation_code('TESTDISABLED', 'user_f', 'device_f', 'install_f', 'req_disabled');
    IF r.ok OR r.result_code <> 'disabled' THEN RAISE EXCEPTION 'test 8 failed: disabled code should fail'; END IF;

    SELECT * INTO r FROM redeem_activation_code('NOTEXISTS', 'user_g', 'device_g', 'install_g', 'req_invalid');
    IF r.ok OR r.result_code <> 'invalid_code' THEN RAISE EXCEPTION 'test 9 failed: invalid code should fail'; END IF;

    SELECT * INTO r FROM redeem_activation_code(' mixed-case ', 'user_h', 'device_h', 'install_h', 'req_normalized');
    IF NOT r.ok THEN RAISE EXCEPTION 'test 11 failed: normalized code should redeem original code'; END IF;
    SELECT * INTO r FROM redeem_activation_code('MIXEDCASE', 'user_i', 'device_i', 'install_i', 'req_normalized_second');
    IF r.ok OR r.result_code <> 'used' THEN RAISE EXCEPTION 'test 11 failed: normalized variants must not bypass used status'; END IF;

    BEGIN
        PERFORM * FROM redeem_activation_code('FAILROLLBACK', NULL, 'device_z', 'install_z', 'req_fail_rollback');
        RAISE EXCEPTION 'test 10 failed: null user should have failed subscription update';
    EXCEPTION WHEN not_null_violation THEN
        SELECT status INTO code_status FROM activation_codes WHERE code = 'FAILROLLBACK';
        IF code_status <> 'unused' THEN
            RAISE EXCEPTION 'test 10 failed: activation code was not rolled back after subscription failure';
        END IF;
    END;
END;
$$;

ROLLBACK;

-- Test 5, true simultaneous redemption with different request_id values, should be run
-- from two sessions against the same unused code. The expected final state is exactly
-- one success row and activation_codes.status = 'used'.

