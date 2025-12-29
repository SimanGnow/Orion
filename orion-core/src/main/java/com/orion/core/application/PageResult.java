//package com.orion.core.application;
//
//import lombok.Data;
//import org.springframework.data.domain.Page;
//
//import java.util.List;
//
//@Data
//public class PageResult<T> {
//    private List<T> content;
//    private int pageNum;
//    private int size;
//    private long total;
//    private int totalPages;
//    private boolean first;
//    private boolean last;
//    private boolean empty;
//
//    public PageResult(Page<T> page) {
//        this.content = page.getContent();
//        this.pageNum = page.getNumber() + 1;
//        this.size = page.getSize();
//        this.total = page.getTotalElements();
//        this.totalPages = page.getTotalPages();
//        this.first = page.isFirst();
//        this.last = page.isLast();
//        this.empty = page.isEmpty();
//    }
//
//    public static <T> PageResult<T> of(Page<T> page) {
//        return new PageResult<>(page);
//    }
//}