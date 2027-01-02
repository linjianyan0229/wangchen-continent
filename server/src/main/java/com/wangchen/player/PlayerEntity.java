package com.wangchen.player;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import org.apache.ibatis.type.JdbcType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@TableName(value = "players", autoResultMap = true)
public class PlayerEntity {
    public static final String DEFAULT_SECT_NAME = "散修";
    public static final String DEFAULT_SECT_TITLE = "无门无派";
    @TableId(type = IdType.AUTO)
    private Long id;
    @TableField("user_id")
    private Long userId;
    @TableField("dao_name")
    private String daoName;
    @TableField("avatar_code")
    private String avatarCode;
    @TableField("sect_name")
    private String sectName = DEFAULT_SECT_NAME;
    @TableField("sect_title")
    private String sectTitle = DEFAULT_SECT_TITLE;
    @TableField("spirit_root")
    private String spiritRoot;
    private String alchemyRank = "NONE";
    private Instant vitalsUpdatedAt;
    private Instant mutedUntil;
    public String getAlchemyRank() { return alchemyRank; }
    public void setAlchemyRank(String rank) { this.alchemyRank = rank; }
    public Instant getVitalsUpdatedAt() { return vitalsUpdatedAt; }
    public void setVitalsUpdatedAt(Instant at) { this.vitalsUpdatedAt = at; }
    public Instant getMutedUntil() { return mutedUntil; }
    public void setMutedUntil(Instant until) { this.mutedUntil = until; }
    @TableField("realm_code")
    private String realmCode;
    @TableField("realm_order")
    private Integer realmOrder;
    private Long exp;
    @TableField("spirit_stones")
    private Long spiritStones;
    private Integer stamina;
    @TableField("max_stamina")
    private Integer maxStamina;
    @TableField("stamina_updated_at")
    private Instant staminaUpdatedAt;
    private Integer hp;
    @TableField("max_hp")
    private Integer maxHp;
    private Integer mp;
    @TableField("max_mp")
    private Integer maxMp;
    private Integer atk;
    private Integer def;
    private Integer spd;
    @TableField("idle_region_code")
    private String idleRegionCode;
    @TableField("idle_settled_at")
    private Instant idleSettledAt;
    @TableField("idle_exp_remainder")
    private BigDecimal idleExpRemainder = BigDecimal.ZERO;
    @TableField("idle_stones_remainder")
    private BigDecimal idleStonesRemainder = BigDecimal.ZERO;
    @TableField("exp_buff_until")
    private Instant expBuffUntil;
    @TableField("exp_buff_started_at")
    private Instant expBuffStartedAt;
    @TableField("exp_buff_ratio")
    private java.math.BigDecimal expBuffRatio = java.math.BigDecimal.ZERO;
    @TableField(value = "flags", jdbcType = JdbcType.OTHER, typeHandler = PlayerJsonTypeHandler.class)
    private Map<String, Object> flags;
    @Version
    private Integer version;
    @TableField("last_online_at")
    private Instant lastOnlineAt;
    @TableField("created_at")
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getDaoName() { return daoName; }
    public void setDaoName(String daoName) { this.daoName = daoName; }
    public String getAvatarCode() { return avatarCode; }
    public void setAvatarCode(String avatarCode) { this.avatarCode = avatarCode; }
    public String getSectName() { return sectName; }
    public void setSectName(String sectName) { this.sectName = sectName; }
    public String getSectTitle() { return sectTitle; }
    public void setSectTitle(String sectTitle) { this.sectTitle = sectTitle; }
    public String getSpiritRoot() { return spiritRoot; }
    public void setSpiritRoot(String spiritRoot) { this.spiritRoot = spiritRoot; }
    public String getRealmCode() { return realmCode; }
    public void setRealmCode(String realmCode) { this.realmCode = realmCode; }
    public Integer getRealmOrder() { return realmOrder; }
    public void setRealmOrder(Integer realmOrder) { this.realmOrder = realmOrder; }
    public Long getExp() { return exp; }
    public void setExp(Long exp) { this.exp = exp; }
    public Long getSpiritStones() { return spiritStones; }
    public void setSpiritStones(Long spiritStones) { this.spiritStones = spiritStones; }
    public Integer getStamina() { return stamina; }
    public void setStamina(Integer stamina) { this.stamina = stamina; }
    public Integer getMaxStamina() { return maxStamina; }
    public void setMaxStamina(Integer maxStamina) { this.maxStamina = maxStamina; }
    public Instant getStaminaUpdatedAt() { return staminaUpdatedAt; }
    public void setStaminaUpdatedAt(Instant staminaUpdatedAt) { this.staminaUpdatedAt = staminaUpdatedAt; }
    public Integer getHp() { return hp; }
    public void setHp(Integer hp) { this.hp = hp; }
    public Integer getMaxHp() { return maxHp; }
    public void setMaxHp(Integer maxHp) { this.maxHp = maxHp; }
    public Integer getMp() { return mp; }
    public void setMp(Integer mp) { this.mp = mp; }
    public Integer getMaxMp() { return maxMp; }
    public void setMaxMp(Integer maxMp) { this.maxMp = maxMp; }
    public Integer getAtk() { return atk; }
    public void setAtk(Integer atk) { this.atk = atk; }
    public Integer getDef() { return def; }
    public void setDef(Integer def) { this.def = def; }
    public Integer getSpd() { return spd; }
    public void setSpd(Integer spd) { this.spd = spd; }
    public String getIdleRegionCode() { return idleRegionCode; }
    public void setIdleRegionCode(String idleRegionCode) { this.idleRegionCode = idleRegionCode; }
    public Instant getIdleSettledAt() { return idleSettledAt; }
    public void setIdleSettledAt(Instant idleSettledAt) { this.idleSettledAt = idleSettledAt; }
    public BigDecimal getIdleExpRemainder() { return idleExpRemainder; }
    public void setIdleExpRemainder(BigDecimal value) { this.idleExpRemainder = value; }
    public BigDecimal getIdleStonesRemainder() { return idleStonesRemainder; }
    public void setIdleStonesRemainder(BigDecimal value) { this.idleStonesRemainder = value; }
    public Instant getExpBuffUntil() { return expBuffUntil; }
    public void setExpBuffUntil(Instant expBuffUntil) { this.expBuffUntil = expBuffUntil; }
    public Instant getExpBuffStartedAt() { return expBuffStartedAt; }
    public void setExpBuffStartedAt(Instant expBuffStartedAt) { this.expBuffStartedAt = expBuffStartedAt; }
    public java.math.BigDecimal getExpBuffRatio() { return expBuffRatio; }
    public void setExpBuffRatio(java.math.BigDecimal expBuffRatio) { this.expBuffRatio = expBuffRatio; }
    public Map<String, Object> getFlags() { return flags; }
    public void setFlags(Map<String, Object> flags) { this.flags = flags; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Instant getLastOnlineAt() { return lastOnlineAt; }
    public void setLastOnlineAt(Instant lastOnlineAt) { this.lastOnlineAt = lastOnlineAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
