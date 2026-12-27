package com.revo.backend.common.validation;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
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
    private static final Pattern EMAIL_AT_BYPASS_MASK_PATTERN = Pattern.compile(
            "(?:[a-z0-9._%+-]+\\s*)?(?:a\\s*cong|\\[at\\]|\\(at\\))\\s*(?:gmail|yahoo|outlook|hotmail|icloud|mail)(?:\\.[a-z]{2,})?"
    );
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?:https?://|www\\.)"
    );
    private static final Pattern FULL_URL_PATTERN = Pattern.compile(
            "(?:https?://|www\\.)\\S+"
    );
    private static final Pattern BARE_DOMAIN_PATTERN = Pattern.compile(
            "(?<![a-z0-9])[a-z0-9-]+\\.(?:com|vn|me|net|org|io|ly|gg|co|info|xyz)(?![a-z0-9])"
    );
    private static final Pattern FULL_BARE_DOMAIN_PATTERN = Pattern.compile(
            "(?<![a-z0-9])[a-z0-9-]+\\.(?:com|vn|me|net|org|io|ly|gg|co|info|xyz)(?:/[^\\s,.;!?)]*)?(?![a-z0-9])"
    );
    private static final Pattern ALNUM_TOKEN_PATTERN = Pattern.compile("[a-z0-9]+");
    private static final Pattern ADDRESS_TOKEN_PATTERN = Pattern.compile("[a-z0-9/]+");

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

    /**
     * Dùng riêng cho Chat (F03): thay thế toàn bộ đoạn vi phạm 5 luật chống rò rỉ
     * thông tin liên hệ / địa chỉ chi tiết thành {@code ***} thay vì chặn gửi.
     */
    public String mask(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return rawText;
        }

        String working = ZERO_WIDTH_PATTERN
                .matcher(Normalizer.normalize(rawText, Normalizer.Form.NFKC))
                .replaceAll("");
        if (working.isBlank()) {
            return working;
        }

        // Xây chuỗi ASCII không dấu viết thường kèm bảng ánh xạ 1-1 ngược về chỉ số của working.
        StringBuilder foldedSb = new StringBuilder(working.length());
        int[] origStart = new int[Math.max(working.length() * 2, 16)];
        int[] origEnd = new int[origStart.length];
        int foldedLen = 0;

        for (int i = 0; i < working.length(); ) {
            int cp = working.codePointAt(i);
            int charCount = Character.charCount(cp);
            String piece = working.substring(i, i + charCount);
            String foldedPiece = foldToAscii(piece.toLowerCase(Locale.ROOT));
            for (int k = 0; k < foldedPiece.length(); k++) {
                if (foldedLen >= origStart.length) {
                    origStart = Arrays.copyOf(origStart, origStart.length * 2);
                    origEnd = Arrays.copyOf(origEnd, origEnd.length * 2);
                }
                foldedSb.append(foldedPiece.charAt(k));
                origStart[foldedLen] = i;
                origEnd[foldedLen] = i + charCount;
                foldedLen++;
            }
            i += charCount;
        }

        if (foldedLen == 0) {
            return working;
        }

        String folded = foldedSb.toString();
        String foldedNoDates = blankValidDatesPreservingLength(folded);
        List<int[]> foldedSpans = new ArrayList<>();

        // Luật 5b (GPS)
        addRegexMatches(GPS_COORDINATE_PATTERN, folded, foldedSpans);

        // Luật 1: chuỗi >= 7 chữ số
        Matcher digitMatcher = SEVEN_OR_MORE_DIGITS_PATTERN.matcher(foldedNoDates);
        while (digitMatcher.find()) {
            int start = digitMatcher.start();
            int end = digitMatcher.end();
            while (end > start && !Character.isDigit(foldedNoDates.charAt(end - 1))) {
                end--;
            }
            if (start > 0 && foldedNoDates.charAt(start - 1) == '+') {
                start--;
            }
            if (end > start) {
                foldedSpans.add(new int[]{start, end});
            }
        }

        // Luật 2: số đọc bằng chữ hoặc trộn chữ-số >= 7 chữ số liên tiếp
        collectSpokenOrMixedDigitSpans(foldedNoDates, foldedSpans);

        // Luật 3: email, email lách dấu @, URL và tên miền trần
        addRegexMatches(EMAIL_PATTERN, folded, foldedSpans);
        addRegexMatches(EMAIL_AT_BYPASS_MASK_PATTERN, folded, foldedSpans);
        Matcher urlMatcher = FULL_URL_PATTERN.matcher(folded);
        while (urlMatcher.find()) {
            int start = urlMatcher.start();
            int end = trimTrailingUrlPunctuation(folded, start, urlMatcher.end());
            if (end > start) {
                foldedSpans.add(new int[]{start, end});
            }
        }
        addRegexMatches(FULL_BARE_DOMAIN_PATTERN, folded, foldedSpans);

        // Luật 4: nền tảng & phương thức thanh toán ngoài
        addRegexMatches(EXTERNAL_PLATFORM_PATTERN, folded, foldedSpans);

        // Luật 5a: từ khóa địa chỉ kèm cụm số gần kề trong cùng mệnh đề
        collectDetailedAddressSpans(folded, foldedSpans);

        // Luật 5b: hẻm nhiều xuyệt (>= 3 đoạn số, loại trừ ngày hợp lệ)
        Matcher alleyMatcher = MULTI_SLASH_ALLEY_PATTERN.matcher(folded);
        while (alleyMatcher.find()) {
            if (!isValidDateTriple(
                    alleyMatcher.group(1),
                    alleyMatcher.group(2),
                    alleyMatcher.group(3),
                    alleyMatcher.group(4)
            )) {
                foldedSpans.add(new int[]{alleyMatcher.start(), alleyMatcher.end()});
            }
        }

        if (foldedSpans.isEmpty()) {
            return rawText;
        }

        // Ánh xạ sang tọa độ chuỗi working, sắp xếp và gộp các đoạn chồng lấp hoặc chỉ cách bởi khoảng trắng.
        List<int[]> origSpans = new ArrayList<>(foldedSpans.size());
        for (int[] span : foldedSpans) {
            int fs = Math.max(0, span[0]);
            int fe = Math.min(foldedLen, span[1]);
            if (fe > fs) {
                origSpans.add(new int[]{origStart[fs], origEnd[fe - 1]});
            }
        }
        origSpans.sort(Comparator.comparingInt((int[] a) -> a[0]).thenComparingInt(a -> a[1]));

        List<int[]> merged = new ArrayList<>();
        for (int[] span : origSpans) {
            if (merged.isEmpty()) {
                merged.add(span);
                continue;
            }
            int[] last = merged.get(merged.size() - 1);
            if (span[0] <= last[1] || working.substring(last[1], span[0]).isBlank()) {
                last[1] = Math.max(last[1], span[1]);
            } else {
                merged.add(span);
            }
        }

        StringBuilder result = new StringBuilder(working.length());
        int cursor = 0;
        for (int[] span : merged) {
            if (span[0] > cursor) {
                result.append(working, cursor, span[0]);
            }
            result.append("***");
            cursor = span[1];
        }
        if (cursor < working.length()) {
            result.append(working, cursor, working.length());
        }
        return result.toString();
    }

    private static void addRegexMatches(Pattern pattern, String text, List<int[]> spans) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            if (matcher.end() > matcher.start()) {
                spans.add(new int[]{matcher.start(), matcher.end()});
            }
        }
    }

    private static int trimTrailingUrlPunctuation(String text, int start, int end) {
        int cur = end;
        while (cur > start) {
            char c = text.charAt(cur - 1);
            if (c == '.' || c == ',' || c == '!' || c == '?' || c == ';' || c == ':' || c == ')') {
                cur--;
            } else {
                break;
            }
        }
        return cur;
    }

    private static String blankValidDatesPreservingLength(String text) {
        Matcher matcher = STANDALONE_DATE_PATTERN.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        char[] chars = text.toCharArray();
        do {
            int day = Integer.parseInt(matcher.group(1));
            int month = Integer.parseInt(matcher.group(2));
            if (day >= 1 && day <= 31 && month >= 1 && month <= 12) {
                Arrays.fill(chars, matcher.start(), matcher.end(), ' ');
            }
        } while (matcher.find());
        return new String(chars);
    }

    private static void collectSpokenOrMixedDigitSpans(String foldedNoDates, List<int[]> spans) {
        Matcher m = ALNUM_TOKEN_PATTERN.matcher(foldedNoDates);
        int runDigits = 0;
        int runStart = -1;
        int runEnd = -1;
        while (m.find()) {
            String token = m.group();
            int add = 0;
            if (ALL_DIGITS_PATTERN.matcher(token).matches()) {
                add = token.length();
            } else if (VIETNAMESE_DIGIT_WORDS.contains(token)) {
                add = 1;
            }
            if (add > 0) {
                if (runDigits == 0) {
                    runStart = m.start();
                }
                runDigits += add;
                runEnd = m.end();
            } else {
                if (runDigits >= 7) {
                    spans.add(new int[]{runStart, runEnd});
                }
                runDigits = 0;
                runStart = -1;
                runEnd = -1;
            }
        }
        if (runDigits >= 7) {
            spans.add(new int[]{runStart, runEnd});
        }
    }

    private record IndexedToken(String text, int start, int end) {}

    private static void collectDetailedAddressSpans(String folded, List<int[]> spans) {
        Matcher sep = ADDRESS_CLAUSE_SPLIT_PATTERN.matcher(folded);
        int clauseStart = 0;
        while (sep.find()) {
            collectClauseAddressSpans(folded, clauseStart, sep.start(), spans);
            clauseStart = sep.end();
        }
        collectClauseAddressSpans(folded, clauseStart, folded.length(), spans);
    }

    private static void collectClauseAddressSpans(
            String folded,
            int clauseStart,
            int clauseEnd,
            List<int[]> spans
    ) {
        if (clauseEnd <= clauseStart) {
            return;
        }
        List<IndexedToken> tokens = new ArrayList<>();
        Matcher tm = ADDRESS_TOKEN_PATTERN.matcher(folded).region(clauseStart, clauseEnd);
        while (tm.find()) {
            String tok = tm.group();
            if (!tok.isEmpty() && !isSlashOnly(tok)) {
                tokens.add(new IndexedToken(tok, tm.start(), tm.end()));
            }
        }

        int size = tokens.size();
        for (int i = 0; i < size; i++) {
            for (String[] keyword : ADDRESS_KEYWORDS) {
                if (!matchesIndexedKeywordAt(tokens, i, keyword)) {
                    continue;
                }
                int endIdx = i + keyword.length - 1;
                int kwStart = tokens.get(i).start();
                int kwEnd = tokens.get(endIdx).end();

                int forwardLimit = Math.min(size - 1, endIdx + 3);
                for (int j = endIdx + 1; j <= forwardLimit; j++) {
                    if (containsDigit(tokens.get(j).text())) {
                        spans.add(new int[]{kwStart, tokens.get(j).end()});
                    }
                }

                int backwardLimit = Math.max(0, i - 2);
                for (int j = i - 1; j >= backwardLimit; j--) {
                    if (startsWithDigit(tokens.get(j).text())) {
                        spans.add(new int[]{tokens.get(j).start(), kwEnd});
                    }
                }
            }
        }
    }

    private static boolean matchesIndexedKeywordAt(
            List<IndexedToken> tokens,
            int start,
            String[] keyword
    ) {
        if (start + keyword.length > tokens.size()) {
            return false;
        }
        for (int k = 0; k < keyword.length; k++) {
            if (!tokens.get(start + k).text().equals(keyword[k])) {
                return false;
            }
        }
        return true;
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
