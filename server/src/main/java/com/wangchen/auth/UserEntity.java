package com.wangchen.auth;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;

@TableName("users")
public class UserEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    @JsonIgnore
    @TableField("password_hash")
    private String passwordHash;
    private String role;
    private Integer status;
    @JsonIgnore
    @TableField("registered_ip")
    private String registeredIp;
    @JsonIgnore
    @TableField("last_login_ip")
    private String lastLoginIp;
    @TableField("created_at")
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public Integer getStatus() { return status; }
    public String getRegisteredIp() { return registeredIp; }
    public void setRegisteredIp(String value) { registeredIp = value; }
    public String getLastLoginIp() { return lastLoginIp; }
    public void setLastLoginIp(String value) { lastLoginIp = value; }
    public void setStatus(Integer status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
