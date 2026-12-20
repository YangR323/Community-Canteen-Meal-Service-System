package com.canteen.common;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.canteen.dto.PageVO;

/**
 * 分页参数规范化与 Page→PageVO 转换；未传 page/size 时返回第一页全部数据。
 */
public final class PageUtil {

    private PageUtil() {
    }

    public static <T> Page<T> of(Integer page, Integer size) {
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 20 : Math.min(size, 500);
        return new Page<>(p, s);
    }

    public static <T> PageVO<T> vo(IPage<T> page) {
        return new PageVO<>(page.getRecords(), page.getTotal(), (int) page.getCurrent(), (int) page.getSize());
    }
}
