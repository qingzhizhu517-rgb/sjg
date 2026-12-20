package com.sjg.service;

import com.sjg.exception.BusinessException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 只解析首张工作表。所有行校验通过后才交给业务服务写库。 */
record SpreadsheetRow(Row row, DataFormatter formatter) {
    static <T> List<T> read(MultipartFile file, Function<SpreadsheetRow, T> parse) {
        if (file == null || file.isEmpty()) throw new BusinessException("请选择非空的 Excel 文件");
        List<T> records = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (var stream = new BufferedInputStream(file.getInputStream());
             Workbook book = WorkbookFactory.create(stream)) {
            if (book.getNumberOfSheets() == 0) throw new BusinessException("Excel 文件中没有工作表");
            for (Row row : book.getSheetAt(0)) {
                if (row.getRowNum() == 0 || isEmpty(row, formatter)) continue;
                var entry = new SpreadsheetRow(row, formatter);
                if (entry.text(0).isBlank()) throw entry.invalid(0, "名称或标题不能为空");
                records.add(parse.apply(entry));
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BusinessException("无法读取 Excel，请核对文件格式、内容和加密状态");
        }
        if (records.isEmpty()) throw new BusinessException("首张工作表没有可导入的数据，请在表头下填写记录");
        return records;
    }

    private static boolean isEmpty(Row row, DataFormatter formatter) {
        for (Cell cell : row) {
            if (!formatter.formatCellValue(cell).isBlank()) return false;
        }
        return true;
    }

    String text(int column) {
        Cell cell = row.getCell(column);
        if (cell != null && (cell.getCellType() == CellType.FORMULA || cell.getCellType() == CellType.ERROR)) {
            throw invalid(column, "请将公式或错误单元格替换为实际值");
        }
        return formatter.formatCellValue(cell).trim();
    }

    BigDecimal decimal(int column) {
        Cell cell = row.getCell(column);
        if (cell == null || cell.getCellType() == CellType.BLANK) return null;
        if (cell.getCellType() == CellType.NUMERIC) {
            if (DateUtil.isCellDateFormatted(cell)) throw invalid(column, "请填写数字，不能使用日期格式");
            return BigDecimal.valueOf(cell.getNumericCellValue());
        }
        String value = text(column);
        try {
            return value.isEmpty() ? null : new BigDecimal(value);
        } catch (NumberFormatException e) {
            throw invalid(column, "请填写有效数字");
        }
    }

    Long id(int column) {
        BigDecimal value = decimal(column);
        if (value == null) return null;
        try {
            long id = value.longValueExact();
            if (id > 0) return id;
        } catch (ArithmeticException e) {
            throw invalid(column, "关联 ID 必须是有效的正整数");
        }
        throw invalid(column, "关联 ID 必须是正整数");
    }

    Integer year(int column) {
        BigDecimal value = decimal(column);
        try {
            return value == null ? null : value.intValueExact();
        } catch (ArithmeticException e) {
            throw invalid(column, "年份必须是有效的整数");
        }
    }

    private BusinessException invalid(int column, String reason) {
        return new BusinessException("第 " + (row.getRowNum() + 1) + " 行，第 " + (column + 1) + " 列，" + reason);
    }
}
