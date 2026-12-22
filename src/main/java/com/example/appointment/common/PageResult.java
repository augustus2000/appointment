package com.example.appointment.common;

import lombok.Data;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * 分页结果。
 */
@Data
public class PageResult<T> {

    private List<T> list;
    private long total;
    private int page;
    private int size;

    public static <T> PageResult<T> of(List<T> list, long total, int page, int size) {
        PageResult<T> result = new PageResult<>();
        result.list = list;
        result.total = total;
        result.page = page;
        result.size = size;
        return result;
    }

    public static <E, T> PageResult<T> of(Page<E> source, Function<E, T> mapper) {
        return of(source.getContent().stream().map(mapper).toList(),
                source.getTotalElements(), source.getNumber() + 1, source.getSize());
    }
}