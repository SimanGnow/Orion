//package com.orion.core.application;
//
//import org.springframework.data.domain.Page;
//import org.springframework.data.domain.PageRequest;
//import org.springframework.data.domain.Sort;
//
//import java.util.function.Function;
//
//public final class PageUtil {
//
//    private PageUtil() {
//    }
//
//    public static PageRequest toPageRequest(PageQuery pageQuery) {
//        pageQuery.validate();
//        Sort sort = pageQuery.getSort();
//        if (sort.isUnsorted()) {
//            return PageRequest.of(pageQuery.getPageNum() - 1, pageQuery.getPageSize());
//        } else {
//            return PageRequest.of(pageQuery.getPageNum() - 1, pageQuery.getPageSize(), sort);
//        }
//    }
//
//    public static PageRequest toPageRequest(int pageNum, int pageSize) {
//        int validatedPageNum = pageNum < 1 ? PageQuery.DEFAULT_PAGE_NUM : pageNum;
//        int validatedPageSize = pageSize < 1 ? PageQuery.DEFAULT_PAGE_SIZE : pageSize;
//        if (validatedPageSize > PageQuery.MAX_PAGE_SIZE) {
//            validatedPageSize = PageQuery.MAX_PAGE_SIZE;
//        }
//        return PageRequest.of(validatedPageNum - 1, validatedPageSize);
//    }
//
//    public static PageRequest toPageRequest(int pageNum, int pageSize, Sort sort) {
//        PageRequest pageRequest = toPageRequest(pageNum, pageSize);
//        return sort != null ? pageRequest.withSort(sort) : pageRequest;
//    }
//
//    public static <T> PageResult<T> toPageResult(Page<T> page) {
//        return PageResult.of(page);
//    }
//
//    /**
//     * 便捷映射：将 Page<E> 映射为 PageResult<V>。
//     */
//    public static <E, V> PageResult<V> mapToPageResult(Page<E> page, Function<E, V> mapper) {
//        Page<V> mapped = page.map(mapper);
//        return PageResult.of(mapped);
//    }
//}
