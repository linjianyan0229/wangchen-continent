-- Existing v0.1 characters already store equipment and cultivation bonuses. Apply the
-- same one-time root adjustments used when rebuilding these totals from their sources.
UPDATE players SET
    atk = atk + CASE WHEN spirit_root='METAL' AND atk>0 THEN greatest(1,round(atk*0.03)) ELSE 0 END,
    def = def + CASE WHEN spirit_root='EARTH' AND def>0 THEN greatest(1,round(def*0.06)) ELSE 0 END,
    max_mp = max_mp + CASE WHEN spirit_root='WATER' AND max_mp>0 THEN greatest(1,round(max_mp*0.08)) ELSE 0 END,
    spd = spd + CASE WHEN spirit_root='WIND' THEN 2 ELSE 0 END
WHERE spirit_root IN ('METAL','EARTH','WATER','WIND');
