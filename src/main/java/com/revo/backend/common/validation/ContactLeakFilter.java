package com.revo.backend.common.validation;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ lọc chống rò rỉ thông tin liên hệ và địa chỉ vật lý chi tiết ngoài hệ thống.
 * Chỉ kiểm tra trên bản sao chuỗi đã chuẩn hóa (không chỉnh sửa nội dung gốc người dùng nhập)
 * và chặn cứng với HTTP 422 (CONTACT_INFO_NOT_ALLOWED) theo 5 luật đã quy định.
 */
@Component
public class ContactLeakFilter {

    static final String MSG_PHONE_OR_ACCOUNT =
            "Không được gửi số điện thoại hoặc số tài khoản. Nếu muốn nhắc đến giá tiền, vui lòng viết dạng chữ (ví dụ: 1 triệu 2 hoặc 1tr2).";
    static final String MSG_EMAIL_OR_LINK =
            "Vui lòng không chia sẻ email hoặc liên kết ngoài ứng dụng để đảm bảo an toàn giao dịch trên Revo.";
    static final String MSG_EXTERNAL_PLATFORM =
            "Vui lòng không trao đổi nền tảng liên hệ hoặc phương thức thanh toán ngoài ứng dụng Revo.";
    static final String MSG_DETAILED_ADDRESS =
            "Không được chia sẻ địa chỉ vật lý chi tiết (số nhà, hẻm, căn hộ, tọa độ) ngoài hệ thống để đảm bảo an toàn giao dịch.";

    private static final Pattern ZERO_WIDTH_PATTERN =
            Pattern.compile("[\\u200B-\\u200D\\uFEFF\\u00AD]");
    private static final Pattern WHITESPACE_PATTERN =
            Pattern.compile("\\s+");
    private static final Pattern COMBINING_MARKS_PATTERN =
            Pattern.compile("\\p{M}+");

    // Ngày tháng độc lập dd/mm/yyyy (1..31 / 1..12 / 19xx|20xx) được loại trừ khỏi luật đếm chữ số
    // và hẻm nhiều xuyệt để không chặn nhầm các câu như "mua ngày 15/12/2025".
    private static final Pattern STANDALONE_DATE_PATTERN = Pattern.compile(
            "(?<![a-z0-9/])(\\d{1,2})/(\\d{1,2})/((?:19|20)\\d{2})(?![a-z0-9/])"
    );

    // Luật 1: chuỗi >= 7 chữ số liên tiếp (có thể ngăn cách bởi dấu câu hoặc khoảng trắng)
    private static final Pattern SEVEN_OR_MORE_DIGITS_PATTERN = Pattern.compile(
            "(?:\\d[\\s.\\-_/+()]*){7,}"
    );

    // Luật 2: số đọc bằng chữ hoặc trộn chữ-số >= 7 chữ số liên tiếp
    private static final Pattern NON_ALNUM_PATTERN = Pattern.compile("[^a-z0-9]+");
    private static final Pattern ALL_DIGITS_PATTERN = Pattern.compile("\\d+");
    private static final Set<String> VIETNAMESE_DIGIT_WORDS = Set.of(
            "khong", "ko", "o",
            "mot", "hai", "ba", "bon", "tu",
            "nam", "lam", "sau", "bay", "tam", "chin"
    );

    // Luật 3: email, email lách dấu @, URL và tên miền trần
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}"
    );
    private static final Pattern EMAIL_AT_BYPASS_PATTERN = Pattern.compile(
            "(?:a\\s*cong|\\[at\\]|\\(at\\))\\s*(?:gmail|yahoo|outlook|hotmail|icloud|mail)"
    );
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?:https?://|www\\.)"
    );
    private static final Pattern BARE_DOMAIN_PATTERN = Pattern.compile(
            "(?<![a-z0-9])[a-z0-9-]+\\.(?:com|vn|me|net|org|io|ly|gg|co|info|xyz)(?![a-z0-9])"
    );

    // Luật 4: blocklist nền tảng & phương thức thanh toán ngoài (không chặn "chuyen khoan" đứng một mình hay "vnpay")
    private static final Pattern EXTERNAL_PLATFORM_PATTERN = Pattern.compile(
            "(?<![a-z0-9])(?:zalo|zl|tele|telegram|fb|facebook|messenger|insta|instagram|tiktok|viber|whatsapp|line|"
                    + "sdt|so\\s+dien\\s+thoai|stk|so\\s+tai\\s+khoan|momo|zalopay|"
                    + "ck\\s+rieng|chuyen\\s+khoan\\s+rieng|giao\\s+dich\\s+ngoai|coc\\s+truoc)(?![a-z0-9])"
    );

    // Luật 5a: từ khóa địa chỉ đi kèm cụm số gần kề trong cùng một mệnh đề
    private static final Pattern ADDRESS_CLAUSE_SPLIT_PATTERN = Pattern.compile("[,.;!?]+");
    private static final Pattern ADDRESS_TOKEN_SPLIT_PATTERN = Pattern.compile("[^a-z0-9/]+");
    private static final List<String[]> ADDRESS_KEYWORDS = List.of(
            new String[]{"so", "nha"},
            new String[]{"dia", "chi"},
            new String[]{"hem"},
            new String[]{"ngo"},
            new String[]{"ngach"},
            new String[]{"duong"},
            new String[]{"chung", "cu"},
            new String[]{"can", "ho"},
            new String[]{"toa"},
            new String[]{"lau"},
            new String[]{"tang"},
            new String[]{"block"},
            new String[]{"lo"},
            new String[]{"kdc"},
            new String[]{"khu", "dan", "cu"}
    );

    // Luật 5b: hẻm nhiều xuyệt (>= 3 đoạn số) và tọa độ GPS
    private static final Pattern MULTI_SLASH_ALLEY_PATTERN = Pattern.compile(
            "\\b(\\d+[a-z]?)/(\\d+[a-z]?)/(\\d+[a-z]?)((?:/\\d+[a-z]?)*)\\b"
    );
    private static final Pattern GPS_COORDINATE_PATTERN = Pattern.compile(
            "(?<!\\d)-?\\d{1,3}\\.\\d{4,}\\s*[,;\\s]\\s*-?\\d{1,3}\\.\\d{4,}(?!\\d)"
    );

    public void validate(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return;
        }

        // Tiền xử lý trên bản sao chuỗi: NFKC -> xóa ký tự tàng hình -> lower + gom khoảng trắng -> bỏ dấu + đ->d.
        String nfkc = Normalizer.normalize(rawText, Normalizer.Form.NFKC);
        String cleaned = ZERO_WIDTH_PATTERN.matcher(nfkc).replaceAll("");
        String normalized = WHITESPACE_PATTERN.matcher(cleaned.toLowerCase(Locale.ROOT))
                .replaceAll(" ")
                .trim();
        if (normalized.isEmpty()) {
            return;
        }
        String asciiFolded = foldToAscii(normalized);

        // Kiểm tra tọa độ GPS (Luật 5b) trước Luật 1 để tọa độ 7+ chữ số (vd: 10.7626, 106.6601)
        // trả đúng thông điệp địa chỉ/tọa độ.
        if (GPS_COORDINATE_PATTERN.matcher(normalized).find()) {
            throw new BusinessException(ErrorCode.CONTACT_INFO_NOT_ALLOWED, MSG_DETAILED_ADDRESS);
        }

        // Loại trừ ngày tháng hợp lệ dd/mm/yyyy trên bản sao dùng cho Luật 1 và Luật 2.
        String normalizedForDigits = maskValidDates(normalized);
        String asciiFoldedForDigits = maskValidDates(asciiFolded);

        // Luật 1: Chuỗi từ 7 chữ số trở lên.
        if (SEVEN_OR_MORE_DIGITS_PATTERN.matcher(normalizedForDigits).find()) {
            throw new BusinessException(ErrorCode.CONTACT_INFO_NOT_ALLOWED, MSG_PHONE_OR_ACCOUNT);
        }

        // Luật 2: Số đọc bằng chữ hoặc trộn chữ-số >= 7 chữ số liên tiếp.
        if (hasSevenConsecutiveSpokenOrMixedDigits(asciiFoldedForDigits)) {
            throw new BusinessException(ErrorCode.CONTACT_INFO_NOT_ALLOWED, MSG_PHONE_OR_ACCOUNT);
        }

        // Luật 3: Email và đường dẫn / tên miền ngoài.
        if (matchesEmailOrLink(normalized) || matchesEmailOrLink(asciiFolded)) {
            throw new BusinessException(ErrorCode.CONTACT_INFO_NOT_ALLOWED, MSG_EMAIL_OR_LINK);
        }

        // Luật 4: Blocklist từ khóa nền tảng & thanh toán ngoài.
        if (EXTERNAL_PLATFORM_PATTERN.matcher(asciiFolded).find()) {
            throw new BusinessException(ErrorCode.CONTACT_INFO_NOT_ALLOWED, MSG_EXTERNAL_PLATFORM);
        }

        // Luật 5a & 5b: Địa chỉ vật lý chi tiết (từ khóa + số gần kề, hẻm nhiều xuyệt).
        if (hasDetailedAddressKeywordWithNumber(asciiFolded) || hasMultiSlashAlley(normalized)) {
            throw new BusinessException(ErrorCode.CONTACT_INFO_NOT_ALLOWED, MSG_DETAILED_ADDRESS);
        }
    }

    private static String foldToAscii(String input) {
        String decomposed = Normalizer.normalize(input, Normalizer.Form.NFD);
        return COMBINING_MARKS_PATTERN.matcher(decomposed)
                .replaceAll("")
                .replace('đ', 'd')
                .replace('Đ', 'd');
    }

    private static String maskValidDates(String text) {
        Matcher matcher = STANDALONE_DATE_PATTERN.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        do {
            int day = Integer.parseInt(matcher.group(1));
            int month = Integer.parseInt(matcher.group(2));
            if (day >= 1 && day <= 31 && month >= 1 && month <= 12) {
                matcher.appendReplacement(sb, " date ");
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
            }
        } while (matcher.find());
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static boolean hasSevenConsecutiveSpokenOrMixedDigits(String asciiFolded) {
        String[] tokens = NON_ALNUM_PATTERN.split(asciiFolded);
        int consecutiveDigits = 0;
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            if (ALL_DIGITS_PATTERN.matcher(token).matches()) {
                consecutiveDigits += token.length();
            } else if (VIETNAMESE_DIGIT_WORDS.contains(token)) {
                consecutiveDigits += 1;
            } else {
                consecutiveDigits = 0;
            }
            if (consecutiveDigits >= 7) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesEmailOrLink(String text) {
        return EMAIL_PATTERN.matcher(text).find()
                || EMAIL_AT_BYPASS_PATTERN.matcher(text).find()
                || URL_PATTERN.matcher(text).find()
                || BARE_DOMAIN_PATTERN.matcher(text).find();
    }

    private static boolean hasDetailedAddressKeywordWithNumber(String asciiFolded) {
        // Kiểm tra trong từng mệnh đề (tách theo dấu , . ; ! ?) để tránh ghép nhầm số ở mệnh đề trước
        // (vd: "bản 8/256, giao đường xa nhớ bọc kỹ") với từ khóa địa chỉ ở mệnh đề sau.
        for (String clause : ADDRESS_CLAUSE_SPLIT_PATTERN.split(asciiFolded)) {
            if (clauseHasAddressKeywordWithNumber(clause)) {
                return true;
            }
        }
        return false;
    }

    private static boolean clauseHasAddressKeywordWithNumber(String clause) {
        String[] rawTokens = ADDRESS_TOKEN_SPLIT_PATTERN.split(clause);
        List<String> tokens = new ArrayList<>(rawTokens.length);
        for (String token : rawTokens) {
            if (!token.isEmpty() && !isSlashOnly(token)) {
                tokens.add(token);
            }
        }

        int size = tokens.size();
        for (int i = 0; i < size; i++) {
            for (String[] keyword : ADDRESS_KEYWORDS) {
                if (!matchesKeywordAt(tokens, i, keyword)) {
                    continue;
                }
                int end = i + keyword.length - 1;

                // Từ khóa đứng trước token chứa chữ số trong khoảng 0..2 từ trung gian
                int forwardLimit = Math.min(size - 1, end + 3);
                for (int j = end + 1; j <= forwardLimit; j++) {
                    if (containsDigit(tokens.get(j))) {
                        return true;
                    }
                }

                // Token bắt đầu bằng chữ số đứng ngay trước từ khóa trong khoảng 0..1 từ trung gian
                int backwardLimit = Math.max(0, i - 2);
                for (int j = i - 1; j >= backwardLimit; j--) {
                    if (startsWithDigit(tokens.get(j))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean matchesKeywordAt(List<String> tokens, int start, String[] keyword) {
        if (start + keyword.length > tokens.size()) {
            return false;
        }
        for (int k = 0; k < keyword.length; k++) {
            if (!tokens.get(start + k).equals(keyword[k])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSlashOnly(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (token.charAt(i) != '/') {
                return false;
            }
        }
        return true;
    }

    private static boolean containsDigit(String token) {
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c >= '0' && c <= '9') {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWithDigit(String token) {
        if (token.isEmpty()) {
            return false;
        }
        char first = token.charAt(0);
        return first >= '0' && first <= '9';
    }

    private static boolean hasMultiSlashAlley(String normalized) {
        Matcher matcher = MULTI_SLASH_ALLEY_PATTERN.matcher(normalized);
        while (matcher.find()) {
            String seg1 = matcher.group(1);
            String seg2 = matcher.group(2);
            String seg3 = matcher.group(3);
            String extra = matcher.group(4);
            if (!isValidDateTriple(seg1, seg2, seg3, extra)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isValidDateTriple(String seg1, String seg2, String seg3, String extra) {
        if (extra != null && !extra.isEmpty()) {
            return false;
        }
        if (!seg1.matches("\\d{1,2}")
                || !seg2.matches("\\d{1,2}")
                || !seg3.matches("(?:19|20)\\d{2}")) {
            return false;
        }
        int day = Integer.parseInt(seg1);
        int month = Integer.parseInt(seg2);
        return day >= 1 && day <= 31 && month >= 1 && month <= 12;
    }
}
