package com.revo.backend.common.validation;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

class ContactLeakFilterTest {

    private ContactLeakFilter filter;

    @BeforeEach
    void setUp() {
        filter = new ContactLeakFilter();
    }

    @Test
    void shouldAllowNullAndBlankStrings() {
        assertDoesNotThrow(() -> filter.validate(null));
        assertDoesNotThrow(() -> filter.validate(""));
        assertDoesNotThrow(() -> filter.validate("   \t\n  "));
        assertDoesNotThrow(() -> filter.validate("\u200B\u200C\uFEFF"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0912345678",
            "Gọi mình 0912.345.678 nhé",
            "Liên hệ 0912-345-678",
            "+84 912 345 678",
            "(091) 234 5678",
            "0912_345/678",
            "Số của mình ０９１２３４５６７８",
            "Liên hệ 𝟎𝟗𝟏𝟐𝟑𝟒𝟓𝟔𝟕𝟖",
            "Gọi 0912\u200B345\u200C678\uFEFF",
            "Tài khoản 19034567890123",
            "Mã số 1234567"
    })
    void shouldBlockRule1SevenOrMoreDigits(String input) {
        BusinessException ex = assertThrows(BusinessException.class, () -> filter.validate(input));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
        assertEquals(ContactLeakFilter.MSG_PHONE_OR_ACCOUNT, ex.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "không chín một hai ba bốn năm sáu bảy tám",
            "khong chin mot hai ba bon nam",
            "o chin mot hai ba tu lam sau bay tam",
            "ko chin 12345",
            "09 một hai 34 năm 678",
            "liên hệ không 91 hai 3456"
    })
    void shouldBlockRule2SpokenOrMixedDigits(String input) {
        BusinessException ex = assertThrows(BusinessException.class, () -> filter.validate(input));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
        assertEquals(ContactLeakFilter.MSG_PHONE_OR_ACCOUNT, ex.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Gửi vào user.test@gmail.com nha",
            "Email mình là abc a còng gmail",
            "Liên hệ abc a cong yahoo",
            "Nhắn qua user[at]outlook",
            "Gửi tới shop (at) hotmail",
            "Xem thêm ở https://example.org/item",
            "Link http://shop.test/abc",
            "Vào www.myshop.test xem ảnh",
            "Nhắn zalo.me/shopabc nhé",
            "Xem fb.com/userabc",
            "Nhắn t.me/abcxyz",
            "Bấm bit.ly/abc123",
            "Truy cập shop.vn để mua"
    })
    void shouldBlockRule3EmailAndExternalLinks(String input) {
        BusinessException ex = assertThrows(BusinessException.class, () -> filter.validate(input));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
        assertEquals(ContactLeakFilter.MSG_EMAIL_OR_LINK, ex.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Nhắn zalo mình gửi thêm ảnh",
            "Add zl nhé",
            "Liên hệ qua tele",
            "Nhắn telegram cho tiện",
            "Inbox fb mình",
            "Tìm facebook tên này",
            "Nhắn messenger nha",
            "Gửi qua insta",
            "Xem instagram của mình",
            "Follow tiktok nhé",
            "Gọi viber đi",
            "Nhắn whatsapp",
            "Chat qua line nhé",
            "Cho mình xin sdt",
            "Nhắn số điện thoại nha",
            "Gửi stk mình chuyển",
            "Cho số tài khoản đi",
            "Chuyển momo cho nhanh",
            "Thanh toán zalopay nhé",
            "Nhận ck riêng giảm giá",
            "Chuyển khoản riêng đỡ phí",
            "Mình giao dịch ngoài cho rẻ",
            "Đặt cọc trước 200k nhé"
    })
    void shouldBlockRule4ExternalPlatformsAndOffPlatformPayment(String input) {
        BusinessException ex = assertThrows(BusinessException.class, () -> filter.validate(input));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
        assertEquals(ContactLeakFilter.MSG_EXTERNAL_PLATFORM, ex.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Qua số nhà 45 Lê Lợi xem máy",
            "Địa chỉ của mình 88 Pasteur",
            "Vào hẻm 123/4 Phạm Hùng",
            "Ngõ 12 Đào Tấn",
            "Ngách 5/2 phố Huế",
            "Ở đường 3/2 nhé",
            "120 đường Nguyễn Trãi",
            "45/2 hẻm Phạm Hùng",
            "Lên tầng 8 tòa B12",
            "Mình ở căn hộ A502",
            "Chung cư Vinhomes tòa S2",
            "Lầu 5 block C2",
            "Lô B1 khu dân cư 13E",
            "KDC 13E Bình Chánh",
            "Giao tới 123/45/6 nhé",
            "123/45/6",
            "Hẻm 12a/34/56b",
            "Tọa độ 10.7626, 106.6601",
            "Ghim map 10.762622 106.660172"
    })
    void shouldBlockRule5DetailedAddressAndGps(String input) {
        BusinessException ex = assertThrows(BusinessException.class, () -> filter.validate(input));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
        assertEquals(ContactLeakFilter.MSG_DETAILED_ADDRESS, ex.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Nhà ở 123/45/6 nhé",
            "Địa chỉ 15/12/2025/4",
            "15/12/2025/4"
    })
    void shouldNotExemptFourSegmentAlleyOrOverlappingAddressPatterns(String input) {
        BusinessException ex = assertThrows(BusinessException.class, () -> filter.validate(input));
        assertEquals(ErrorCode.CONTACT_INFO_NOT_ALLOWED, ex.getErrorCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, ex.getErrorCode().getHttpStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "1 triệu 2",
            "1tr2",
            "500.000",
            "iPhone 15 256GB",
            "máy mới 9/10",
            "bản 8/256",
            "mua ngày 15/12/2025",
            "hóa đơn ngày 20/12 còn đủ",
            "giao đường xa nhớ bọc kỹ",
            "Bản 8/256, giao đường xa nhớ bọc kỹ, phường Chánh Hưng, TP.HCM",
            "phường Chánh Hưng, TP.HCM",
            "mình thanh toán VNPay trên app rồi",
            "có chuyển khoản qua VNPay được không?",
            "mình đặt mua online trên Revo",
            "cho mình xin feedback sản phẩm nhé"
    })
    void shouldAllowLegitimateMessagesWithoutFalsePositives(String input) {
        assertDoesNotThrow(() -> filter.validate(input));
        assertEquals(input, filter.mask(input));
    }

    @Test
    void shouldMaskContactLeaksToTripleAsteriskWithoutBlocking() {
        assertEquals("***", filter.mask("01234567899"));
        assertEquals("Gọi mình *** nhé", filter.mask("Gọi mình 0912.345.678 nhé"));
        assertEquals("Liên hệ *** nhé", filter.mask("Liên hệ +84 912 345 678 nhé"));
        assertEquals("***", filter.mask("không chín một hai ba bốn năm sáu bảy tám"));
        assertEquals("Gửi vào *** nha", filter.mask("Gửi vào user.test@gmail.com nha"));
        assertEquals("Xem *** nhé", filter.mask("Xem fb.com/userabc nhé"));
        assertEquals("Nhắn *** hoặc qua *** Phạm Hùng nhé",
                filter.mask("Nhắn zalo 0912345678 hoặc qua hẻm 123/4 Phạm Hùng nhé"));
        assertEquals("Ghim map ***", filter.mask("Ghim map 10.7626, 106.6601"));
        assertEquals("***", filter.mask("Tọa độ 10.7626, 106.6601"));
    }
}
