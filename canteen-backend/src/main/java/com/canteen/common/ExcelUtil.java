package com.canteen.common;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.event.AnalysisEventListener;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * EasyExcel 封装：导出可指定业务表头，导入按表头名称读取每行。
 */
public final class ExcelUtil {

    private ExcelUtil() {
    }

    /** 导出 Excel；header 为每个列的业务表头，rows 为每行数据（与 header 顺序一致）。 */
    public static void write(OutputStream out, String sheetName, List<String> header, List<List<Object>> rows) {
        List<List<String>> head = new ArrayList<>();
        for (String h : header) {
            head.add(List.of(h));
        }
        EasyExcel.write(out).head(head).sheet(sheetName).doWrite(rows);
    }

    /** 一个导出工作表：表头与行数据顺序一致。 */
    public record Sheet(String name, List<String> header, List<List<Object>> rows) {
    }

    /** 同一份 Excel 写入多个工作表，用于统计看板导出。 */
    public static void writeSheets(OutputStream out, List<Sheet> sheets) {
        ExcelWriter writer = EasyExcel.write(out).build();
        try {
            int index = 0;
            for (Sheet sheet : sheets) {
                List<List<String>> head = new ArrayList<>();
                for (String h : sheet.header()) {
                    head.add(List.of(h));
                }
                WriteSheet writeSheet = EasyExcel.writerSheet(index++, sheet.name()).head(head).build();
                writer.write(sheet.rows(), writeSheet);
            }
        } finally {
            writer.finish();
        }
    }

    /** 输出导入模板：仅表头。 */
    public static void writeTemplate(OutputStream out, String sheetName, List<String> header) {
        write(out, sheetName, header, List.of());
    }

    /** 读取 Excel 首个工作表，回调参数为「表头名 -> 单元格值」映射。 */
    public static void read(InputStream in, BiConsumer<Map<Integer, String>, Map<Integer, String>> onRow) {
        read(in, 1, onRow);
    }

    /** 读取 Excel 首个工作表，指定表头行号（1 起），回调参数为「表头名 -> 单元格值」映射。 */
    public static void read(InputStream in, int headRowNumber, BiConsumer<Map<Integer, String>, Map<Integer, String>> onRow) {
        EasyExcel.read(in, new AnalysisEventListener<Map<Integer, String>>() {
            private Map<Integer, String> head;

            @Override
            public void invokeHeadMap(Map<Integer, String> headMap, AnalysisContext context) {
                // 跳过空列：把表头映射为非空列的“列号 -> 列名”，避免表头中间有空列时错位
                Map<Integer, String> compact = new java.util.LinkedHashMap<>();
                for (Map.Entry<Integer, String> e : headMap.entrySet()) {
                    if (e.getValue() != null && !e.getValue().isBlank()) {
                        compact.put(e.getKey(), e.getValue());
                    }
                }
                this.head = compact;
            }

            @Override
            public void invoke(Map<Integer, String> data, AnalysisContext context) {
                onRow.accept(head, data);
            }

            @Override
            public void doAfterAllAnalysed(AnalysisContext context) {
            }
        }).sheet().headRowNumber(headRowNumber).doRead();
    }
}
