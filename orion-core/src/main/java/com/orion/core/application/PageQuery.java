//package com.orion.core.application;
//
//import lombok.Data;
//import org.springframework.data.domain.Sort;
//
//import java.util.ArrayList;
//import java.util.List;
//
//
//@Data
//public abstract class PageQuery {
//    /**
//     * 默认分页页数
//     */
//    public static final int DEFAULT_PAGE_NUM = 1;
//    /**
//     * 默认分页大小
//     */
//    public static final int DEFAULT_PAGE_SIZE = 10;
//    /**
//     * 最大分页大小
//     */
//    public static final int MAX_PAGE_SIZE = 100;
//
//    protected Integer pageNum = DEFAULT_PAGE_NUM;
//    protected Integer pageSize = DEFAULT_PAGE_SIZE;
//    protected List<Sort.Order> sortOrders = new ArrayList<>();
//    protected String keyword;
//
//    public void addSort(Sort.Direction direction, String property) {
//        sortOrders.add(new Sort.Order(direction, property));
//    }
//
//    public void addSort(String property) {
//        addSort(Sort.Direction.ASC, property);
//    }
//
//    public Sort getSort() {
//        return Sort.by(sortOrders);
//    }
//
//    public void validate() {
//        if (pageNum == null || pageNum < 1) {
//            pageNum = DEFAULT_PAGE_NUM;
//        }
//        if (pageSize == null || pageSize < 1) {
//            pageSize = DEFAULT_PAGE_SIZE;
//        }
//        if (pageSize > MAX_PAGE_SIZE) {
//            pageSize = MAX_PAGE_SIZE;
//        }
//    }
//}
