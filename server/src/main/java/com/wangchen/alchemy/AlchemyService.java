package com.wangchen.alchemy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.wangchen.alchemy.AlchemyCatalog.AlchemyMaterial;
import com.wangchen.alchemy.AlchemyCatalog.Recipe;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.item.ItemGrantService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.sect.SectSupport;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AlchemyService {
    public record AlchemyRecipe(String code, String name, String outputItemCode, int requiredRealmOrder,
                                int spiritStones, int successPercent, int effectiveSuccessPercent,
                                int critPercent, int effectiveCritPercent, String requiredAlchemyRank, boolean unlocked, List<AlchemyMaterial> materials) {}
    public record AlchemyBrewResult(String recipeCode, boolean success, boolean critical, String outputItemCode,
                                    int quantity, int effectiveSuccessPercent, long spiritStones, long exp) {}
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final TimeProvider time;
    private final AlchemyCatalog catalog;
    private final AlchemyRoll roll;
    private final ObjectMapper json;
    private final ItemGrantService grants;

    public AlchemyService(JdbcTemplate jdbc, PlayerAccess access, TimeProvider time, AlchemyCatalog catalog,
                          AlchemyRoll roll, ObjectMapper json, ItemGrantService grants) {
        this.jdbc = jdbc;
        this.access = access;
        this.time = time;
        this.catalog = catalog;
        this.roll = roll;
        this.json = json;
        this.grants = grants;
    }

    public List<AlchemyRecipe> recipes() {
        var player = access.lockCurrent();
        int vein = SectSupport.vein(jdbc, player.getId());
        var rank = AlchemyRank.valueOf(player.getAlchemyRank());
        return catalog.recipes().stream().map(r -> preview(r, vein, rank)).toList();
    }

    static AlchemyRecipe preview(Recipe r, int vein, AlchemyRank rank) {
        return new AlchemyRecipe(r.code(), r.name(), r.outputItemCode(), r.requiredRealmOrder(),
                rank.fee(r.spiritStones()), r.successPercent(), rank.chance(r.successPercent(), vein),
                r.critPercent(), rank.critical(r.critPercent()), r.requiredAlchemyRank().name(),
                rank.compareTo(r.requiredAlchemyRank()) >= 0, r.materials());
    }

    public AlchemyBrewResult brew(String recipeCode) {
        var player = access.lockCurrent();
        long playerId = player.getId();
        var rank = AlchemyRank.valueOf(player.getAlchemyRank());
        access.requireNoBattle(player);
        var recipe = preview(catalog.recipe(recipeCode), SectSupport.vein(jdbc, playerId), rank);
        if (!recipe.unlocked()) throw new BusinessException(403, "请先通过" + AlchemyRank.valueOf(recipe.requiredAlchemyRank()).title + "考核");
        if (player.getRealmOrder() < recipe.requiredRealmOrder()) throw new BusinessException(403, "境界不足，暂不能炼制此丹");
        if (player.getSpiritStones() < recipe.spiritStones()) throw new BusinessException(409, "开炉灵石不足");
        var now = time.now();
        var changes = json.createArrayNode();
        for (var material : recipe.materials()) {
            consume(playerId, material, Timestamp.from(now));
            change(changes, material.itemCode(), -material.quantity());
        }
        int percent = recipe.effectiveSuccessPercent();
        boolean success = roll.hit(percent);
        boolean critical = success && roll.hit(recipe.effectiveCritPercent());
        int quantity = success ? (critical ? 2 : 1) : 0;
        int fee = success ? recipe.spiritStones() : 0;
        int expGain = success ? 0 : 5;
        jdbc.update("""
                UPDATE players SET spirit_stones=spirit_stones-?, exp=exp+?, version=version+1 WHERE id=?
                """, fee, expGain, playerId);
        if (success) {
            grants.grant(playerId, recipe.outputItemCode(), quantity, now);
            change(changes, recipe.outputItemCode(), quantity);
        }
        jdbc.update("""
                INSERT INTO economy_logs(player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'ALCHEMY', ?, CAST(? AS jsonb), ?)
                """, playerId, -fee, changes.toString(), Timestamp.from(now));
        return new AlchemyBrewResult(recipe.code(), success, critical, recipe.outputItemCode(), quantity,
                percent, player.getSpiritStones() - fee, player.getExp() + expGain);
    }

    private static void change(ArrayNode changes, String code, int quantity) {
        changes.addObject().put("itemCode", code).put("quantity", quantity);
    }

    private record Stack(long id, int quantity) {}

    /** Different extra_data snapshots may occupy separate rows. Never consume listed or equipped items. */
    private void consume(long playerId, AlchemyMaterial material, Timestamp now) {
        var stacks = jdbc.query("""
                SELECT id, quantity FROM player_items
                WHERE player_id=? AND item_code=? AND category='MATERIAL' AND status='BAG' ORDER BY id FOR UPDATE
                """, (rs, row) -> new Stack(rs.getLong("id"), rs.getInt("quantity")), playerId, material.itemCode());
        int remaining = material.quantity();
        for (var stack : stacks) {
            if (remaining >= stack.quantity()) {
                jdbc.update("DELETE FROM player_items WHERE id=? AND player_id=?", stack.id(), playerId);
                remaining -= stack.quantity();
            } else {
                jdbc.update("""
                        UPDATE player_items SET quantity=quantity-?, version=version+1, updated_at=? WHERE id=? AND player_id=?
                        """, remaining, now, stack.id(), playerId);
                remaining = 0;
            }
            if (remaining == 0) return;
        }
        throw new BusinessException(409, "炼丹材料不足");
    }
}
