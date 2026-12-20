package com.sjg.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sjg.exception.BusinessException;
import com.sjg.exception.ContentConflictException;
import org.springframework.util.StringUtils;

/** 单条内容写入的通用约束。创建时不允许指定主键，编辑时路径是唯一的目标。 */
final class ContentWrite {
    private ContentWrite() {}

    /** 内容及其审核、来源均先锁业务主键，再锁依赖，避免旧事务快照回写已撤销的状态。 */
    static <T> T lockById(BaseMapper<T> mapper, Long id) {
        return mapper.selectOne(new QueryWrapper<T>().eq("id", id).last("FOR UPDATE"));
    }

    static void validateId(Long targetId, Long providedId) {
        if (providedId != null && !providedId.equals(targetId)) {
            throw new BusinessException(targetId == null ? "新增内容不能指定 ID" : "提交的数据与当前记录 ID 不一致，请刷新后重试");
        }
    }

    static void validateTitle(Long targetId, String title) {
        if ((targetId == null || title != null) && !StringUtils.hasText(title)) {
            throw new BusinessException("名称或标题不能为空");
        }
    }

    static void requireOne(int affected) {
        if (affected != 1) {
            throw new ContentConflictException("记录已发生变化，本次操作未保存，请刷新后重试");
        }
    }
}
