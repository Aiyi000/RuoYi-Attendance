package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.AttBaseEntity;

/**
 * 保存小工具（原 Db.save 语义）：id 为空 insert（雪花主键回填），
 * 否则 updateById；update 影响 0 行（id 在库里不存在）改走 insert。
 * 注意 updateById 默认跳过 null 字段，可清空字段需 LambdaUpdateWrapper 显式 set。
 */
public final class Db {

    private Db() {
    }

    public static <T extends AttBaseEntity> void save(BaseMapper<T> mapper, T entity) {
        if (entity.getId() == null) {
            mapper.insert(entity);
        } else if (mapper.updateById(entity) == 0) {
            mapper.insert(entity);
        }
    }
}
