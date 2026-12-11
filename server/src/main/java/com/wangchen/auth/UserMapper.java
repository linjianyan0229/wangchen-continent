package com.wangchen.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {
    default UserEntity selectByUsername(String username) {
        return selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, username));
    }

    // The lock lasts until commit, including the subsequent count and INSERT.
    @Update("LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE")
    void lockRegistrationTable();

    @Select("SELECT id FROM users WHERE id = #{userId} FOR UPDATE")
    Long lockById(@Param("userId") long userId);
}
