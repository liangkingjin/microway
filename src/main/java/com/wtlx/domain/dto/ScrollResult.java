package com.wtlx.domain.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
/**
 * 分页查询关注作者的游记
 */
public class ScrollResult {
    private List<?> list;
    private Long minTime;
    private Integer offset;
}
