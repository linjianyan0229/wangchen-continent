package com.wangchen.auth;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {
    @Select("SELECT status, role FROM users WHERE id=#{id}")
    UserEntity selectAccess(@Param("id") long id);

    @Select("SELECT id, username, password_hash, role, status FROM users WHERE username=#{username} AND linyan_game_id IS NULL")
    UserEntity selectByUsername(@Param("username") String username);

    @Update("UPDATE users SET registered_ip=#{ip} WHERE id=#{id} AND linyan_game_id IS NOT NULL AND last_login_ip IS NULL")
    int claimRegistrationIp(@Param("id") long id, @Param("ip") String ip);

    // The lock lasts until commit, including the subsequent count and INSERT.
    @Update("LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE")
    void lockRegistrationTable();

    @Select("SELECT id FROM users WHERE id = #{userId} FOR UPDATE")
    Long lockById(@Param("userId") long userId);

    @Select("SELECT EXISTS(SELECT 1 FROM users WHERE registered_ip=#{ip})")
    boolean existsRegisteredIp(@Param("ip") String ip);

    @Update("UPDATE users SET last_login_ip=#{ip} WHERE id=#{userId} AND status=1")
    int updateLoginIp(@Param("userId") long userId, @Param("ip") String ip);
}
