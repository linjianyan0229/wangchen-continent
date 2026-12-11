package com.wangchen.player;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;

/** JSONB binding without depending on a PostgreSQL class at compile time. */
public class PlayerJsonTypeHandler extends BaseTypeHandler<Map<String, Object>> {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() { };

    @Override
    public void setNonNullParameter(PreparedStatement statement, int index,
                                    Map<String, Object> value, JdbcType jdbcType) throws SQLException {
        try {
            statement.setObject(index, JSON.writeValueAsString(value), Types.OTHER);
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot serialize player JSONB", exception);
        }
    }

    @Override
    public Map<String, Object> getNullableResult(ResultSet result, String column) throws SQLException {
        return readObject(result.getString(column));
    }

    @Override
    public Map<String, Object> getNullableResult(ResultSet result, int column) throws SQLException {
        return readObject(result.getString(column));
    }

    @Override
    public Map<String, Object> getNullableResult(CallableStatement statement, int column) throws SQLException {
        return readObject(statement.getString(column));
    }

    static Map<String, Object> readObject(String value) throws SQLException {
        if (value == null) {
            return null;
        }
        try {
            return JSON.readValue(value, OBJECT);
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot parse player JSONB", exception);
        }
    }
}
