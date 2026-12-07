-- 自动编号按国家和直属上级分别记录历史；已有编码与业务关联不重编。
BEGIN;
LOCK TABLE sys_administrative_region IN SHARE ROW EXCLUSIVE MODE;
UPDATE sys_config SET config_value=jsonb_build_object('enabled',coalesce((config_value::jsonb->>'enabled')::boolean,true),'prefix','','digits',2,'start',coalesce((config_value::jsonb->>'start')::bigint,1))::text
WHERE config_key='system.administrativeRegion.codeRule'
  AND NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgrelid='sys_administrative_region'::regclass AND tgname='administrative_region_hierarchy_history' AND NOT tgisinternal);
CREATE OR REPLACE FUNCTION record_administrative_region_code_history() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE old_scope text; new_scope text;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        old_scope := 'administrative-region:' || OLD.country_code || ':' || coalesce(OLD.parent_id::text,'root');
        IF OLD.region_code IS NOT NULL AND OLD.region_code<>'' THEN INSERT INTO base_code_history VALUES(old_scope,OLD.region_code) ON CONFLICT DO NOTHING; END IF;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        new_scope := 'administrative-region:' || NEW.country_code || ':' || coalesce(NEW.parent_id::text,'root');
        IF NEW.region_code IS NOT NULL AND NEW.region_code<>'' THEN INSERT INTO base_code_history VALUES(new_scope,NEW.region_code) ON CONFLICT DO NOTHING; END IF;
    END IF;
    RETURN coalesce(NEW,OLD);
END $$;
INSERT INTO base_code_history(scope_key,code)
SELECT 'administrative-region:' || country_code || ':' || coalesce(parent_id::text,'root'),region_code FROM sys_administrative_region WHERE region_code IS NOT NULL AND region_code<>'' ON CONFLICT DO NOTHING;
DROP TRIGGER IF EXISTS administrative_region_hierarchy_history ON sys_administrative_region;
CREATE TRIGGER administrative_region_hierarchy_history BEFORE INSERT OR UPDATE OR DELETE ON sys_administrative_region
FOR EACH ROW EXECUTE FUNCTION record_administrative_region_code_history();
COMMIT;
