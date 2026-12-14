-- 仅用于 202 租户 1 的晋燃皮带秤，按产品和设备双重校验。由发布事务执行，提交后定向刷新产品物模型缓存。
-- PostgreSQL 属性为窄表，补登记既有报文字段即可，不修改发布状态、千克属性及历史采样。
DO $jrhb200$
DECLARE
    source_id text;
    source_row iot_thing_model%ROWTYPE;
    target_id text;
    target_name text;
    spec jsonb;
BEGIN
    -- 物模型仅主键唯一，短时串行化写入，避免两个迁移或人工编辑同时插入同名属性。
    PERFORM id FROM iot_product
    WHERE tenant_id = 1 AND id = 4 AND product_key = 'JRHB200' AND deleted = 0
      AND status = 1 AND protocol_type = 'tcp' FOR UPDATE;
    IF NOT FOUND OR (SELECT count(*) FROM iot_device WHERE tenant_id = 1 AND product_id = 4
        AND deleted = 0 AND (id, device_name) IN ((15, 'JRW610_001'), (16, 'JRW610_002'))) <> 2 THEN
        RAISE EXCEPTION '晋燃皮带秤产品或设备不匹配，取消迁移';
    END IF;
    LOCK TABLE iot_thing_model IN SHARE ROW EXCLUSIVE MODE;
    FOREACH source_id IN ARRAY ARRAY['totalWeight', 'monthWeight', 'dayWeight', 'shiftWeight', 'batchWeight', 'setWeight']
    LOOP
        SELECT * INTO STRICT source_row FROM iot_thing_model
        WHERE tenant_id = 1 AND product_id = 4 AND product_key = 'JRHB200' AND deleted = 0
          AND type = 1 AND identifier = source_id;
        spec := source_row.property::jsonb;
        IF spec->>'identifier' IS DISTINCT FROM source_id OR spec->>'dataType' IS DISTINCT FROM 'double'
           OR spec->>'accessMode' IS DISTINCT FROM 'r' OR spec#>>'{dataSpecs,unit}' IS DISTINCT FROM 'kilogram'
           OR (spec#>>'{dataSpecs,step}')::numeric IS DISTINCT FROM 0.001 THEN
            RAISE EXCEPTION '千克属性 % 的类型、单位或精度不匹配', source_id;
        END IF;
        -- W610 将同一寄存器的原始克数分别除以 1000 和 1000000，吨保留六位小数。
        target_id := source_id || 'Ton';
        target_name := source_row.name || '（吨）';
        spec := jsonb_build_object('identifier', target_id, 'name', target_name, 'dataType', 'double',
            'accessMode', 'r', 'required', false,
            'dataSpecs', jsonb_build_object('dataType', 'double', 'step', 0.000001, 'unit', 't'));
        IF NOT EXISTS (SELECT 1 FROM iot_thing_model WHERE tenant_id = 1 AND product_id = 4
            AND deleted = 0 AND (lower(identifier) = lower(target_id) OR name = target_name)) THEN
            INSERT INTO iot_thing_model (tenant_id, dept_id, product_id, product_key, identifier, name,
                                         type, property, description)
            VALUES (1, source_row.dept_id, 4, 'JRHB200', target_id, target_name, 1, spec::text,
                    '皮带秤随原始千克属性同步上报的吨值');
        END IF;
        -- 已存在时只接受完全一致的定义，防止绕过大小写匹配或覆盖其他用途的属性。
        IF (SELECT count(*) FROM iot_thing_model WHERE tenant_id = 1 AND product_id = 4 AND deleted = 0
            AND (lower(identifier) = lower(target_id) OR name = target_name)) <> 1
           OR NOT EXISTS (SELECT 1 FROM iot_thing_model WHERE tenant_id = 1 AND product_id = 4 AND deleted = 0
              AND product_key = 'JRHB200' AND type = 1 AND identifier = target_id AND name = target_name
              AND dept_id IS NOT DISTINCT FROM source_row.dept_id AND property::jsonb = spec) THEN
            RAISE EXCEPTION '吨属性 % 已存在且定义冲突，取消迁移', target_id;
        END IF;
    END LOOP;
END
$jrhb200$;
