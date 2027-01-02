import { CDN_ASSETS, CDN_TO_LOCAL_KEY } from './cdnAssets'

/** Compatibility aliases for the previous asset filenames. */
const ASSET_FILES: Record<string, string> = {
  "scene-alchemy-room.webp": "炼丹室.webp",
  "scene-cave-idle-loop-poster.webp": "灵泉洞府动态首帧.webp",
  "scene-cave-idle.webp": "灵泉洞府.webp",
  "scene-crimson-ridge.webp": "赤炎古道.webp",
  "scene-demon-tower.webp": "锁妖塔.webp",
  "scene-explore-wild.webp": "青石荒野.webp",
  "scene-forge-chamber.webp": "洞府器房.webp",
  "scene-market-street.webp": "坊市长街.webp",
  "scene-mist-bamboo.webp": "幽雾竹林.webp",
  "scene-nine-heavens-ruin.webp": "九霄仙墟.webp",
  "scene-ranking-hall.webp": "天骄仙碑殿.webp",
  "scene-secret-chaos-gate.webp": "混沌仙墟.webp",
  "scene-secret-dragon-ruin.webp": "赤炎龙墟.webp",
  "scene-secret-sword-tomb.webp": "太虚剑冢.webp",
  "scene-secret-thunder-palace.webp": "紫霄雷宫.webp",
  "scene-sect-hall.webp": "宗门大殿.webp",
  "scene-thunder-abyss.webp": "落雷绝渊.webp",
  "scene-void-star-sea.webp": "太虚星海.webp",
  "actor_cultivator_cyan.png": "青衫剑修.png",
  "actor_cultivator_cyan_meditate.png": "青衫剑修_打坐.png",
  "actor_cultivator_elder.png": "墨袍道长.png",
  "actor_cultivator_elder_meditate.png": "墨袍道长_打坐.png",
  "actor_cultivator_white.png": "白衣剑修.png",
  "actor_cultivator_white_meditate.png": "白衣剑修_打坐.png",
  "avatar_cultivator_cyan.png": "青衫剑修_头像.png",
  "avatar_cultivator_elder.png": "墨袍道长_头像.png",
  "avatar_cultivator_white.png": "白衣剑修_头像.png",
  "boss_ancient_flame_dragon.png": "焚天古龙残躯.png",
  "boss_chaos_demon_lord.png": "混沌天魔投影.png",
  "boss_sword_sovereign.png": "太虚剑尊残魂.png",
  "boss_thunder_emperor.png": "紫霄雷帝法相.png",
  "monster_celestial_puppet.png": "九霄镇天傀.png",
  "monster_demon_wolf.png": "赤眼妖狼.png",
  "monster_flame_wyrm.png": "赤炎蛟蛇.png",
  "monster_spirit_deer.png": "幽林灵鹿.png",
  "monster_stone_golem.png": "青苔石傀.png",
  "monster_thunder_leopard.png": "雷纹玄豹.png",
  "monster_void_phoenix.png": "太初焚天凰.png",
  "monster_void_sword_spirit.png": "太虚剑灵.png",
  "sect_boss_chaos_star_beast.png": "混沌星兽.png",
  "sect_boss_crimson_wyrm.png": "赤炎煌蛟.png",
  "sect_boss_nether_ape.png": "九幽镇岳魔猿.png",
  "sect_boss_vein_tiger.png": "噬脉玄虎.png",
  "npc_bamboo_maiden.png": "苏清音.png",
  "npc_fire_forger.png": "炎无极.png",
  "npc_herbalist_lin.png": "林悬壶.png",
  "npc_market_merchant.png": "钱多宝.png",
  "npc_star_astrologer.png": "玄微子.png",
  "npc_sword_vagrant.png": "沈沧澜.png",
  "icon_alchemy_furnace.png": "炼丹炉.png",
  "icon_alchemy_pillbox.png": "丹匣.png",
  "icon_badge_alchemist_jr.png": "徽章_初级炼丹师.png",
  "icon_badge_alchemist_master.png": "徽章_丹道宗师.png",
  "icon_badge_alchemist_mid.png": "徽章_中级炼丹师.png",
  "icon_badge_alchemist_saint.png": "徽章_丹圣.png",
  "icon_badge_alchemist_sr.png": "徽章_高级炼丹师.png",
  "icon_book_azure.png": "青云吐纳功.png",
  "icon_book_azure_lotus_heart.png": "青莲净世心经_秘籍.png",
  "icon_book_blazing_yang.png": "赤阳炼气诀_秘籍.png",
  "icon_book_earth_bastion.png": "厚土镇岳诀残卷.png",
  "icon_book_immortal_ascension.png": "渡劫证道经_秘籍.png",
  "icon_book_lotus_rain.png": "青莲甘霖术残卷.png",
  "icon_book_metal_sword_array.png": "庚金剑阵残卷.png",
  "icon_book_nine_heavens.png": "九霄太初真经_秘籍.png",
  "icon_book_thunder.png": "九霄引雷残卷.png",
  "icon_book_void_sword_fall.png": "太虚诛仙剑图.png",
  "icon_book_water_mirror.png": "玄水灵潮术残卷.png",
  "icon_book_wind_blade.png": "疾风断空刃残卷.png",
  "icon_book_wind_cloud.png": "风云御虚诀_秘籍.png",
  "icon_book_wood_vine_bloom.png": "青木枯荣印残卷.png",
  "icon_book_xuanwu_array.png": "玄武镇海阵图.png",
  "icon_book_xuanwu_breath.png": "玄武龟息功_秘籍.png",
  "icon_boss_skull.png": "首领骷髅.png",
  "icon_cult_azure_lotus_heart.png": "青莲净世心经.png",
  "icon_cult_blazing_yang.png": "赤阳炼气诀.png",
  "icon_cult_chaos_sutra.png": "太虚混沌经.png",
  "icon_cult_immortal_ascension.png": "渡劫证道经.png",
  "icon_cult_nine_heavens.png": "九霄太初真经.png",
  "icon_cult_purple_star.png": "紫微星辰诀.png",
  "icon_cult_wind_cloud.png": "风云御虚诀.png",
  "icon_cult_xuanwu_breath.png": "玄武龟息功.png",
  "icon_duel_swords.png": "演武双剑.png",
  "icon_elixir_battle_atk_mid.png": "赤焰焚锋丹.png",
  "icon_elixir_battle_berserk.png": "燃血天罡丹.png",
  "icon_elixir_battle_def.png": "玄龟护元丹.png",
  "icon_elixir_battle_def_mid.png": "寒玉玄甲丹.png",
  "icon_elixir_battle_fury.png": "天罡破军丹.png",
  "icon_elixir_battle_shield.png": "玄冥护盾丹.png",
  "icon_elixir_battle_spd.png": "缩地神行丹.png",
  "icon_elixir_battle_spd_high.png": "星遁流光丹.png",
  "icon_elixir_breakthrough.png": "破境丹.png",
  "icon_elixir_breakthrough_supreme.png": "无量登仙丹.png",
  "icon_elixir_chaos_all_stat.png": "混沌造化丹.png",
  "icon_elixir_dual_medium.png": "玉髓双生丹.png",
  "icon_elixir_dual_small.png": "青露调息丹.png",
  "icon_elixir_dual_supreme.png": "九天清源丹.png",
  "icon_elixir_dujie.png": "九转渡劫金丹.png",
  "icon_elixir_hp.png": "回春丹.png",
  "icon_elixir_hp_large.png": "生生造化丹.png",
  "icon_elixir_hp_medium.png": "大还丹.png",
  "icon_elixir_hp_supreme.png": "九转回天丹.png",
  "icon_elixir_huashen.png": "化神天丹.png",
  "icon_elixir_mp.png": "回灵丹.png",
  "icon_elixir_mp_large.png": "太虚聚灵丹.png",
  "icon_elixir_mp_medium.png": "紫元聚灵丹.png",
  "icon_elixir_mp_supreme.png": "仙源凝露丹.png",
  "icon_elixir_perm_atk.png": "庚金淬锋丹.png",
  "icon_elixir_perm_def.png": "厚土金刚丹.png",
  "icon_elixir_perm_hp.png": "锻骨血参丹.png",
  "icon_elixir_perm_huashen.png": "化神凝元丹.png",
  "icon_elixir_perm_mp.png": "拓脉聚元丹.png",
  "icon_elixir_perm_spd.png": "疾风洗髓丹.png",
  "icon_elixir_perm_yuanying.png": "元婴洗脉丹.png",
  "icon_elixir_raid_immortal_tea.png": "太初仙元露.png",
  "icon_elixir_revive_dew.png": "九转还魂露.png",
  "icon_elixir_revive_supreme.png": "造化回生丹.png",
  "icon_elixir_saint_all_stat.png": "鸿蒙混元丹.png",
  "icon_elixir_saint_incense.png": "太初悟道香.png",
  "icon_elixir_thunder_ward.png": "护心避雷丹.png",
  "icon_elixir_thunder_ward_master.png": "太乙避劫仙丹.png",
  "icon_elixir_thunder_ward_plus.png": "九霄避劫金丹.png",
  "icon_elixir_tonic.png": "凝元散.png",
  "icon_elixir_yuanying.png": "凝婴灵丹.png",
  "icon_equip_azure_jade.png": "青云灵佩.png",
  "icon_equip_bamboo_robe.png": "青竹云纹袍.png",
  "icon_equip_bronze_mirror.png": "八卦护心镜.png",
  "icon_equip_celestial_ring.png": "太初星环.png",
  "icon_equip_chaos_bell.png": "混沌镇界钟.png",
  "icon_equip_chaos_lotus_lamp.png": "混沌青莲灯.png",
  "icon_equip_creation_jade_disc.png": "造化玉碟残片.png",
  "icon_equip_crimson_saber.png": "赤炎断岳刀.png",
  "icon_equip_dao_breaker_sword.png": "渡劫破道剑.png",
  "icon_equip_dao_source_crown.png": "太初道源冠.png",
  "icon_equip_dragon_cuirass.png": "赤龙鳞心甲.png",
  "icon_equip_dragon_scale_robe.png": "焚天龙鳞袍.png",
  "icon_equip_dragon_soul_seal.png": "古龙镇魂印.png",
  "icon_equip_earth_jade_pendant.png": "地火玉珏.png",
  "icon_equip_ember_orb.png": "赤炎火珠.png",
  "icon_equip_frost_armor.png": "玄霜星纹甲.png",
  "icon_equip_huashen_blade.png": "紫微断星刃.png",
  "icon_equip_immortal_aegis.png": "九霄玄仙甲.png",
  "icon_equip_iron_bagua_disc.png": "玄铁八卦盘.png",
  "icon_equip_jade_sword.png": "青锋玉剑.png",
  "icon_equip_lotus_whisk.png": "青莲拂尘.png",
  "icon_equip_mountain_halberd.png": "焚岳重戟.png",
  "icon_equip_nine_heavens_sword.png": "九霄御雷剑.png",
  "icon_equip_nine_nether_seal.png": "九幽镇岳印.png",
  "icon_equip_phoenix_cloak.png": "焚天凰羽衣.png",
  "icon_equip_phoenix_mirror.png": "涅槃玄凰镜.png",
  "icon_equip_primordial_sword.png": "太初斩道剑.png",
  "icon_equip_star_jade_ring.png": "星渊玉心戒.png",
  "icon_equip_star_river_pendant.png": "星河聚灵坠.png",
  "icon_equip_sword_box.png": "太虚剑匣.png",
  "icon_equip_sword_sovereign_blade.png": "剑尊残锋剑.png",
  "icon_equip_thunder_crown.png": "紫霄雷冠.png",
  "icon_equip_thunder_plate.png": "惊雷铁壁甲.png",
  "icon_equip_thunder_silk_armor.png": "紫电金丝甲.png",
  "icon_equip_thunder_spear.png": "紫电龙吟枪.png",
  "icon_equip_tribulation_jade.png": "渡劫护心佩.png",
  "icon_equip_wind_pendant.png": "清风玉佩.png",
  "icon_equip_xuanwu_armor.png": "玄武天罡铠.png",
  "icon_escape_ward.png": "散功避劫符印.png",
  "icon_forge_anvil.png": "洞府锻砧.png",
  "icon_item_lightning_talisman.png": "引雷避劫符.png",
  "icon_item_substitute_doll.png": "替劫灵偶.png",
  "icon_key_chaos_gate.png": "混沌仙门金钥.png",
  "icon_key_dragon_ruin.png": "赤炎龙墟赤钥.png",
  "icon_key_thunder_palace.png": "紫霄雷宫玉钥.png",
  "icon_mail_scroll.png": "山门飞书.png",
  "icon_market_scale.png": "坊市秤砣.png",
  "icon_mat_chaos_crystal.png": "混沌仙晶.png",
  "icon_mat_dragon_marrow.png": "古蛟真髓.png",
  "icon_mat_earth_ember.png": "地火赤晶.png",
  "icon_mat_frost_lotus.png": "寒潭冰莲.png",
  "icon_mat_immortal_jade.png": "九霄仙玉.png",
  "icon_mat_jade_marrow.png": "青玉石髓.png",
  "icon_mat_monster_core.png": "妖兽内丹.png",
  "icon_mat_phoenix_feather.png": "赤凰灵羽.png",
  "icon_mat_reforge_stone.png": "洗练灵石.png",
  "icon_mat_spirit_dew.png": "青竹灵露.png",
  "icon_mat_spirit_herb.png": "百年灵草.png",
  "icon_mat_star_sand.png": "太虚星砂.png",
  "icon_mat_thunder_wood.png": "雷击桃木.png",
  "icon_rank_trophy.png": "天骄玉碑.png",
  "icon_recycle_furnace.png": "回收熔炉.png",
  "icon_scroll_double_exp.png": "悟道灵香.png",
  "icon_secret_key.png": "秘境古钥.png",
  "icon_sect_boss_horn.png": "镇宗号角.png",
  "icon_sect_token.png": "宗门令牌.png",
  "icon_sect_treasury.png": "宗门藏宝阁.png",
  "icon_sect_vein.png": "宗门灵脉.png",
  "icon_skill_earth_bastion.png": "厚土镇岳诀.png",
  "icon_skill_fire_lotus.png": "焚天青莲斩.png",
  "icon_skill_frost_prison.png": "玄冰镇狱印.png",
  "icon_skill_lotus_rain.png": "青莲甘霖术.png",
  "icon_skill_metal_sword_array.png": "庚金剑阵.png",
  "icon_skill_qi_shield.png": "八卦护体金光.png",
  "icon_skill_scroll.png": "功法书卷.png",
  "icon_skill_star_aegis.png": "周天星斗阵.png",
  "icon_skill_sword_qi.png": "青锋剑气.png",
  "icon_skill_thunder.png": "九霄引雷诀.png",
  "icon_skill_void_sword_fall.png": "太虚诛仙剑.png",
  "icon_skill_water_mirror.png": "玄水灵潮术.png",
  "icon_skill_wind_blade.png": "疾风断空刃.png",
  "icon_skill_wood_vine_bloom.png": "青木枯荣印.png",
  "icon_skill_xuanwu_array.png": "玄武镇海阵.png",
  "icon_spirit_stone.png": "灵石.png",
  "icon_storage_bag.png": "储物袋.png",
  "icon_talisman.png": "回春灵符.png",
  "icon_team_banner.png": "组队战旗.png",
  "icon_tower_seal.png": "锁妖塔印.png",
  "icon_tribulation_cloud.png": "天劫雷云.png",
  "vfx_basic_slash.png": "特效_普攻挥砍.png",
  "vfx_boss_chaos_annihilation.png": "特效_首领_混沌湮灭.png",
  "vfx_boss_dragon_inferno.png": "特效_首领_焚天龙息.png",
  "vfx_boss_purple_tribulation.png": "特效_首领_九天劫雷.png",
  "vfx_boss_ten_thousand_swords.png": "特效_首领_万剑归宗.png",
  "vfx_boss_warning_sigil.png": "特效_首领蓄力警示.png",
  "vfx_buff_aura.png": "特效_增益光环.png",
  "vfx_deer_sword_wave.png": "特效_灵鹿剑波.png",
  "vfx_earth_bastion.png": "特效_厚土镇岳诀.png",
  "vfx_elixir_fury_aura.png": "特效_丹药狂怒.png",
  "vfx_elixir_great_heal.png": "特效_丹药大回血.png",
  "vfx_elixir_great_mana.png": "特效_丹药大回灵.png",
  "vfx_elixir_iron_ward.png": "特效_丹药玄甲护体.png",
  "vfx_elixir_shield_ward.png": "特效_丹药护盾.png",
  "vfx_elixir_stat_burst.png": "特效_丹药属性爆发.png",
  "vfx_fire_lotus_cast.png": "特效_焚天青莲_起手.png",
  "vfx_fire_lotus_end.png": "特效_焚天青莲_收尾.png",
  "vfx_fire_lotus_impact.png": "特效_焚天青莲_命中.png",
  "vfx_fire_lotus_release.png": "特效_焚天青莲_释放.png",
  "vfx_flee_smoke.png": "特效_逃跑烟雾.png",
  "vfx_forge_fail_smoke.png": "特效_锻造失败黑烟.png",
  "vfx_forge_hammer_strike.png": "特效_锻造落锤.png",
  "vfx_forge_success_aura.png": "特效_锻造成功.png",
  "vfx_frost_prison_cast.png": "特效_玄冰镇狱_起手.png",
  "vfx_frost_prison_end.png": "特效_玄冰镇狱_收尾.png",
  "vfx_frost_prison_impact.png": "特效_玄冰镇狱_命中.png",
  "vfx_frost_prison_release.png": "特效_玄冰镇狱_释放.png",
  "vfx_golem_rock_slam.png": "特效_石傀重拳.png",
  "vfx_heal_aura.png": "特效_回血灵光.png",
  "vfx_heavy_hit.png": "特效_重击爆裂.png",
  "vfx_hit_spark.png": "特效_命中火花.png",
  "vfx_leopard_thunder_dash.png": "特效_玄豹奔雷.png",
  "vfx_lotus_rain_team.png": "特效_青莲甘霖_群体.png",
  "vfx_mana_aura.png": "特效_回灵波纹.png",
  "vfx_metal_sword_array.png": "特效_庚金剑阵.png",
  "vfx_monster_star_shield.png": "特效_妖兽星盾.png",
  "vfx_reforge_stars.png": "特效_洗练星辉.png",
  "vfx_revive_pillar.png": "特效_还魂光柱.png",
  "vfx_shield_aura.png": "特效_护盾常驻.png",
  "vfx_shield_block.png": "特效_护盾格挡.png",
  "vfx_shield_cast.png": "特效_护盾起阵.png",
  "vfx_shield_end.png": "特效_护盾破碎.png",
  "vfx_star_aegis_cast.png": "特效_周天星斗_起手.png",
  "vfx_star_aegis_end.png": "特效_周天星斗_收尾.png",
  "vfx_star_aegis_impact.png": "特效_周天星斗_命中.png",
  "vfx_star_aegis_release.png": "特效_周天星斗_释放.png",
  "vfx_sword_qi_cast.png": "特效_青锋剑气_起手.png",
  "vfx_sword_qi_end.png": "特效_青锋剑气_收尾.png",
  "vfx_sword_qi_impact.png": "特效_青锋剑气_命中.png",
  "vfx_sword_qi_release.png": "特效_青锋剑气_释放.png",
  "vfx_sword_spirit_rain.png": "特效_太虚剑雨.png",
  "vfx_talisman_cast.png": "特效_符箓施法.png",
  "vfx_thunder_cast.png": "特效_九霄引雷_起手.png",
  "vfx_thunder_end.png": "特效_九霄引雷_收尾.png",
  "vfx_thunder_impact.png": "特效_九霄引雷_命中.png",
  "vfx_thunder_release.png": "特效_九霄引雷_释放.png",
  "vfx_void_sword_fall.png": "特效_太虚诛仙剑.png",
  "vfx_water_mirror.png": "特效_玄水灵潮术.png",
  "vfx_wind_blade.png": "特效_疾风断空刃.png",
  "vfx_wolf_claw_slash.png": "特效_妖狼利爪.png",
  "vfx_wolf_howl_cast.png": "特效_妖狼血啸.png",
  "vfx_wood_vine_bloom.png": "特效_青木枯荣印.png",
  "vfx_wyrm_flame_breath.png": "特效_蛟蛇焚海.png",
  "vfx_xuanwu_array_team.png": "特效_玄武镇海_群体.png",
  "fx-boss-encounter.mp4": "首领登场过场.mp4",
  "fx-breakthrough-ascend.mp4": "破境飞升特效.mp4",
  "fx-breakthrough-ascend.webm": "破境飞升特效.webm",
  "fx-tribulation-lightning.mp4": "天劫落雷特效.mp4",
  "fx-tribulation-lightning.webm": "天劫落雷特效.webm",
  "scene-cave-idle-loop.mp4": "灵泉洞府循环.mp4",
  "scene-cave-idle-loop.webm": "灵泉洞府循环.webm",
  "scene-market-street-loop.mp4": "坊市长街循环.mp4",
  "scene-market-street-loop.webm": "坊市长街循环.webm",
  "scene-sect-hall-loop.mp4": "宗门大殿循环.mp4",
  "scene-sect-hall-loop.webm": "宗门大殿循环.webm",
}

const ACTOR_FILES: Record<string, string> = {
  "actor_cultivator_cyan": "青衫剑修.png",
  "actor_cultivator_elder": "墨袍道长.png",
  "actor_cultivator_white": "白衣剑修.png"
}
const ACTOR_AVATAR_FILES: Record<string, string> = {
  "avatar_cultivator_cyan": "青衫剑修_头像.png",
  "avatar_cultivator_elder": "墨袍道长_头像.png",
  "avatar_cultivator_white": "白衣剑修_头像.png"
}
const ACTOR_MEDITATION_FILES: Record<string, string> = {
  "actor_cultivator_cyan": "青衫剑修_打坐.png",
  "actor_cultivator_elder": "墨袍道长_打坐.png",
  "actor_cultivator_white": "白衣剑修_打坐.png"
}
const SECT_BOSS_FILES: Record<string, string> = {
  "sect_boss_chaos_star_beast": "混沌星兽.png",
  "sect_boss_crimson_wyrm": "赤炎煌蛟.png",
  "sect_boss_nether_ape": "九幽镇岳魔猿.png",
  "sect_boss_vein_tiger": "噬脉玄虎.png"
}
const VFX_FILES: Record<string, string> = {
  "vfx_basic_slash": "特效_普攻挥砍",
  "vfx_boss_chaos_annihilation": "特效_首领_混沌湮灭",
  "vfx_boss_dragon_inferno": "特效_首领_焚天龙息",
  "vfx_boss_purple_tribulation": "特效_首领_九天劫雷",
  "vfx_boss_ten_thousand_swords": "特效_首领_万剑归宗",
  "vfx_boss_warning_sigil": "特效_首领蓄力警示",
  "vfx_buff_aura": "特效_增益光环",
  "vfx_deer_sword_wave": "特效_灵鹿剑波",
  "vfx_earth_bastion": "特效_厚土镇岳诀",
  "vfx_elixir_fury_aura": "特效_丹药狂怒",
  "vfx_elixir_great_heal": "特效_丹药大回血",
  "vfx_elixir_great_mana": "特效_丹药大回灵",
  "vfx_elixir_iron_ward": "特效_丹药玄甲护体",
  "vfx_elixir_shield_ward": "特效_丹药护盾",
  "vfx_elixir_stat_burst": "特效_丹药属性爆发",
  "vfx_fire_lotus_cast": "特效_焚天青莲_起手",
  "vfx_fire_lotus_end": "特效_焚天青莲_收尾",
  "vfx_fire_lotus_impact": "特效_焚天青莲_命中",
  "vfx_fire_lotus_release": "特效_焚天青莲_释放",
  "vfx_flee_smoke": "特效_逃跑烟雾",
  "vfx_forge_fail_smoke": "特效_锻造失败黑烟",
  "vfx_forge_hammer_strike": "特效_锻造落锤",
  "vfx_forge_success_aura": "特效_锻造成功",
  "vfx_frost_prison_cast": "特效_玄冰镇狱_起手",
  "vfx_frost_prison_end": "特效_玄冰镇狱_收尾",
  "vfx_frost_prison_impact": "特效_玄冰镇狱_命中",
  "vfx_frost_prison_release": "特效_玄冰镇狱_释放",
  "vfx_golem_rock_slam": "特效_石傀重拳",
  "vfx_heal_aura": "特效_回血灵光",
  "vfx_heavy_hit": "特效_重击爆裂",
  "vfx_hit_spark": "特效_命中火花",
  "vfx_leopard_thunder_dash": "特效_玄豹奔雷",
  "vfx_lotus_rain_team": "特效_青莲甘霖_群体",
  "vfx_mana_aura": "特效_回灵波纹",
  "vfx_metal_sword_array": "特效_庚金剑阵",
  "vfx_monster_star_shield": "特效_妖兽星盾",
  "vfx_reforge_stars": "特效_洗练星辉",
  "vfx_revive_pillar": "特效_还魂光柱",
  "vfx_shield_aura": "特效_护盾常驻",
  "vfx_shield_block": "特效_护盾格挡",
  "vfx_shield_cast": "特效_护盾起阵",
  "vfx_shield_end": "特效_护盾破碎",
  "vfx_star_aegis_cast": "特效_周天星斗_起手",
  "vfx_star_aegis_end": "特效_周天星斗_收尾",
  "vfx_star_aegis_impact": "特效_周天星斗_命中",
  "vfx_star_aegis_release": "特效_周天星斗_释放",
  "vfx_sword_qi_cast": "特效_青锋剑气_起手",
  "vfx_sword_qi_end": "特效_青锋剑气_收尾",
  "vfx_sword_qi_impact": "特效_青锋剑气_命中",
  "vfx_sword_qi_release": "特效_青锋剑气_释放",
  "vfx_sword_spirit_rain": "特效_太虚剑雨",
  "vfx_talisman_cast": "特效_符箓施法",
  "vfx_thunder_cast": "特效_九霄引雷_起手",
  "vfx_thunder_end": "特效_九霄引雷_收尾",
  "vfx_thunder_impact": "特效_九霄引雷_命中",
  "vfx_thunder_release": "特效_九霄引雷_释放",
  "vfx_void_sword_fall": "特效_太虚诛仙剑",
  "vfx_water_mirror": "特效_玄水灵潮术",
  "vfx_wind_blade": "特效_疾风断空刃",
  "vfx_wolf_claw_slash": "特效_妖狼利爪",
  "vfx_wolf_howl_cast": "特效_妖狼血啸",
  "vfx_wood_vine_bloom": "特效_青木枯荣印",
  "vfx_wyrm_flame_breath": "特效_蛟蛇焚海",
  "vfx_xuanwu_array_team": "特效_玄武镇海_群体"
}
const VIDEO_FILES: Record<string, string> = {
  "fx-boss-encounter": "首领登场过场",
  "fx-breakthrough-ascend": "破境飞升特效",
  "fx-tribulation-lightning": "天劫落雷特效",
  "scene-cave-idle-loop": "灵泉洞府循环",
  "scene-market-street-loop": "坊市长街循环",
  "scene-sect-hall-loop": "宗门大殿循环"
}

function assetKey(path: string): string | undefined {
  const source = path.trim()
  if (source.startsWith('//')) return
  const parts = source.replace(/^\/?assets(?:\/|$)/, '').split('/').filter(Boolean)
  if (!parts.length) return
  try {
    const decoded = parts.map(part => decodeURIComponent(part))
    if (decoded.some(part => part === '.' || part === '..' || /[/\\:\u0000-\u001f\u007f]|%[a-f\d]{2}/i.test(part))) return
    const i = decoded.length - 1
    const filename = decoded[i]!
    if (Object.hasOwn(ASSET_FILES, filename)) decoded[i] = ASSET_FILES[filename]!
    return decoded.join('/')
  } catch {
    return undefined
  }
}

function encodedKey(key: string | undefined): string {
  if (!key) return ''
  try { return key.split('/').map(encodeURIComponent).join('/') }
  catch { return '' }
}

export function localAssetUrl(path: string): string {
  return '/assets/' + encodedKey(assetKey(path))
}

export function cdnAssetUrl(path: string): string | undefined {
  const key = assetKey(path)
  return key && Object.hasOwn(CDN_ASSETS, key) ? CDN_ASSETS[key] : undefined
}

const failedCdnUrls = new Set<string>()
const CDN_FAILURE_LIMIT = 5
let consecutiveFailures = 0

export function resolveAssetFallback(failedUrl: string): string | undefined {
  const key = CDN_TO_LOCAL_KEY.get(failedUrl)
  if (!key) return
  if (!failedCdnUrls.has(failedUrl)) {
    failedCdnUrls.add(failedUrl)
    consecutiveFailures++
  }
  return localAssetUrl(key)
}

export function recordCdnLoad(url: string) {
  if (CDN_TO_LOCAL_KEY.has(url) && !failedCdnUrls.has(url)) consecutiveFailures = 0
}

/** Route new requests around failed CDN images. Already loaded images can be reused. */
export function availableAssetUrl(url: string, reuseLoaded = false): string {
  const key = CDN_TO_LOCAL_KEY.get(url)
  return key && (failedCdnUrls.has(url) || (!reuseLoaded && consecutiveFailures >= CDN_FAILURE_LIMIT))
    ? localAssetUrl(key) : url
}

export function assetUrl(path: string): string {
  const key = assetKey(path)
  if (!key) return '/assets/'
  const base = import.meta.env.VITE_ASSET_BASE_URL?.trim().replace(/\/+$/g, '')
  if (base) return base + '/' + encodedKey(key)
  return Object.hasOwn(CDN_ASSETS, key) ? availableAssetUrl(CDN_ASSETS[key]!) : '/assets/' + encodedKey(key)
}

// Vertical midpoint of the visible silhouette in each square battle sprite.
// These three crouching beasts have more transparent space above them.
const actorCenters = new Map([['赤眼妖狼.png', .60], ['雷纹玄豹.png', .63], ['噬脉玄虎.png', .55]])
export function actorCenterY(portrait: string): number {
  return actorCenters.get(assetKey(portrait)?.split('/').at(-1) ?? '') ?? .5
}

export function actorPortraitPath(code: string, fallback = '青衫剑修.png'): string {
  const file = ACTOR_FILES[code] ?? (code.endsWith('.png') ? code : code + '.png')
  return assetUrl('actors/' + (file || fallback))
}

export function actorAvatarPath(code: string, fallback = '青衫剑修_头像.png'): string {
  const key = code.startsWith('actor_') ? code.replace(/^actor_/, 'avatar_') : code
  return assetUrl('actors/' + (ACTOR_AVATAR_FILES[key] ?? fallback))
}

export function actorMeditatePath(code: string, fallback = '青衫剑修_打坐.png'): string {
  return assetUrl('actors/' + (ACTOR_MEDITATION_FILES[code] ?? fallback))
}

export function sectBossPortraitPath(code: string, fallback = '噬脉玄虎.png'): string {
  return assetUrl('actors/' + (SECT_BOSS_FILES[code] ?? fallback))
}

export function hasVfxAsset(code: string): boolean {
  return Object.hasOwn(VFX_FILES, code.replace(/\.png$/, ''))
}

export function allVfxCodes(): string[] {
  return Object.keys(VFX_FILES)
}

export function vfxAsset(code: string): string {
  const stem = code.endsWith('.png') ? code.slice(0, -4) : code
  return assetUrl('vfx/' + (VFX_FILES[stem] ?? stem) + '.png')
}

export function videoAsset(code: string, extension: 'mp4' | 'webm'): string {
  const stem = code.replace(/\.(?:mp4|webm)$/i, '')
  return assetUrl('video/' + (VIDEO_FILES[stem] ?? stem) + '.' + extension)
}
