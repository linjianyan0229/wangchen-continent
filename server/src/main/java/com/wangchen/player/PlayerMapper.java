package com.wangchen.player;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PlayerMapper extends BaseMapper<PlayerEntity> {
    default PlayerEntity selectByUserId(long userId) {
        return selectOne(new LambdaQueryWrapper<PlayerEntity>()
                .eq(PlayerEntity::getUserId, userId));
    }
}
