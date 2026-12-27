
package com.revo.backend.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {



    INVALID_CREDENTIALS(
            HttpStatus.UNAUTHORIZED,
            "Thông tin đăng nhập không chính xác."
    ),

    ACCOUNT_NOT_VERIFIED(
            HttpStatus.FORBIDDEN,
            "Tài khoản chưa được xác minh."
    ),

    LOGIN_TEMPORARILY_LOCKED(
            HttpStatus.TOO_MANY_REQUESTS,
            "Đăng nhập tạm thời bị khóa. Vui lòng thử lại sau."
    ),

    REFRESH_TOKEN_INVALID(
            HttpStatus.UNAUTHORIZED,
            "Refresh Token không hợp lệ."
    ),

    REFRESH_TOKEN_EXPIRED(
            HttpStatus.UNAUTHORIZED,
            "Refresh Token đã hết hạn."
    ),

    SESSION_REVOKED(
            HttpStatus.UNAUTHORIZED,
            "Phiên đăng nhập đã bị thu hồi."
    ),

    REFRESH_TOKEN_ALREADY_ROTATED(
            HttpStatus.CONFLICT,
            "Refresh Token đã được thay thế bởi yêu cầu khác."
    ),

    OTP_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mã xác minh không hợp lệ."
    ),

    OTP_EXPIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mã xác minh đã hết hạn."
    ),

    OTP_ALREADY_USED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mã xác minh đã được sử dụng."
    ),

    OTP_ATTEMPTS_EXCEEDED(
            HttpStatus.TOO_MANY_REQUESTS,
            "Bạn đã nhập sai mã xác minh quá số lần cho phép."
    ),

    ACCOUNT_ALREADY_VERIFIED(
            HttpStatus.CONFLICT,
            "Tài khoản đã được xác minh."
    ),

    PHONE_ALREADY_VERIFIED(
            HttpStatus.CONFLICT,
            "Số điện thoại này đã được xác minh cho tài khoản của bạn."
    ),

    OTP_RESEND_TOO_SOON(
            HttpStatus.TOO_MANY_REQUESTS,
            "Vui lòng đợi ít nhất 60 giây trước khi gửi lại OTP."
    ),

    ACCOUNT_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy tài khoản."
    ),

    CONTACT_ALREADY_USED(
            HttpStatus.CONFLICT,
            "Email hoặc số điện thoại đã được sử dụng."
    ),

    OTP_DELIVERY_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE,
            "Chưa thể gửi mã xác minh. Vui lòng thử lại."
    ),

    UNAUTHORIZED(
            HttpStatus.UNAUTHORIZED,
            "Bạn cần đăng nhập để thực hiện thao tác này."
    ),

    FORBIDDEN(
            HttpStatus.FORBIDDEN,
            "Bạn không có quyền thực hiện thao tác này."
    ),

    VALIDATION_ERROR(
            HttpStatus.BAD_REQUEST,
            "Dữ liệu không hợp lệ."
    ),

    LISTING_LOCKED(
            HttpStatus.CONFLICT,
            "Bài đăng đang có giao dịch chưa hoàn tất."
    ),


    CATEGORY_INACTIVE(
            HttpStatus.CONFLICT,
            "Danh mục đã ngừng sử dụng."
    ),

    INVALID_FILTER(
            HttpStatus.BAD_REQUEST,
            "Bộ lọc tìm kiếm không hợp lệ."
    ),

    INVALID_PAGINATION(
            HttpStatus.BAD_REQUEST,
            "Tham số phân trang không hợp lệ."
    ),

    INVALID_PRICE_RANGE(
            HttpStatus.BAD_REQUEST,
            "Khoảng giá không hợp lệ."
    ),

    INVALID_LISTING_ID(
            HttpStatus.BAD_REQUEST,
        "Mã bài đăng không hợp lệ."
    ),

    LISTING_NOT_FOUND(
            HttpStatus.NOT_FOUND,
        "Không tìm thấy bài đăng."
    ),

    INVALID_IMAGE(
            HttpStatus.BAD_REQUEST,
        "Hình ảnh không hợp lệ."
    ),

    IMAGE_TOO_LARGE(
            HttpStatus.PAYLOAD_TOO_LARGE,
        "Hình ảnh vượt quá dung lượng cho phép."
    ),

    MEDIA_STORAGE_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE,
        "Không thể lưu hình ảnh. Vui lòng thử lại."
    ),

    ACCOUNT_RESTRICTED(
            HttpStatus.FORBIDDEN,
        "Tài khoản đang bị hạn chế thực hiện thao tác này."
    ),

    CATEGORY_NOT_FOUND(
            HttpStatus.NOT_FOUND,
        "Danh mục không tồn tại."
    ),

    INVALID_IMAGE_SET(
            HttpStatus.UNPROCESSABLE_CONTENT,
        "Danh sách hình ảnh không hợp lệ."
    ),

    UPLOAD_TOKEN_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
        "Upload token không hợp lệ hoặc đã được sử dụng."
    ),

    UPLOAD_TOKEN_EXPIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
        "Upload token đã hết hạn."
    ),


    NOT_LISTING_OWNER(
            HttpStatus.FORBIDDEN,
            "Bạn không phải chủ sở hữu bài đăng."
    ),


    LISTING_ADMIN_HIDDEN(
            HttpStatus.CONFLICT,
            "Bài đăng đang bị quản trị viên ẩn."
    ),

    LISTING_NOT_EDITABLE(
            HttpStatus.CONFLICT,
            "Trạng thái bài đăng không cho phép chỉnh sửa."
    ),

    SOLD_LISTING_IMMUTABLE(
            HttpStatus.CONFLICT,
        "Bài đăng đã bán không thể xóa hoặc chỉnh sửa."
    ),
    INVALID_AI_INPUT(
            HttpStatus.BAD_REQUEST,
            "Dữ liệu yêu cầu gợi ý AI không hợp lệ."
    ),

    AI_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE,
            "Dịch vụ AI tạm thời không khả dụng."
    ),

    AI_TIMEOUT(
            HttpStatus.GATEWAY_TIMEOUT,
            "AI phản hồi quá thời gian cho phép."
    ),
    // C01 - Gửi yêu cầu mua

    LISTING_NOT_AVAILABLE(
            HttpStatus.CONFLICT,
            "Bài đăng hiện không nhận yêu cầu mua."
    ),

    CANNOT_BUY_OWN_LISTING(
            HttpStatus.FORBIDDEN,
            "Bạn không thể mua bài đăng của chính mình."
    ),

    PURCHASE_REQUEST_ALREADY_PENDING(
            HttpStatus.CONFLICT,
            "Bạn đã có yêu cầu mua đang chờ cho bài này."
    ),

    DELIVERY_ADDRESS_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Vui lòng bổ sung địa chỉ nhận hàng hợp lệ."
    ),

    INVALID_DELIVERY_CONTACT(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Số điện thoại người nhận không hợp lệ."
    ),

    CONTACT_PHONE_REQUIRED(
            HttpStatus.FORBIDDEN,
            "Cần xác minh số điện thoại liên hệ để giao dịch."
    ),

    INVALID_REQUEST_ID(
            HttpStatus.BAD_REQUEST,
            "ID yêu cầu mua không hợp lệ."
    ),

    PURCHASE_REQUEST_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy yêu cầu mua."
    ),

    PURCHASE_REQUEST_NOT_PENDING(
            HttpStatus.CONFLICT,
            "Yêu cầu mua không còn ở trạng thái chờ xác nhận."
    ),

    PURCHASE_REQUEST_EXPIRED(
            HttpStatus.CONFLICT,
            "Yêu cầu mua đã hết thời hạn xử lý."
    ),

    ORDER_ALREADY_EXISTS(
            HttpStatus.CONFLICT,
            "Sản phẩm đã có đơn hàng đang xử lý."
    ),

    PARTICIPANT_NOT_ELIGIBLE(
            HttpStatus.CONFLICT,
            "Người mua hoặc người bán không đủ điều kiện giao dịch."
    ),

    INVALID_REQUEST_BODY(
            HttpStatus.BAD_REQUEST,
            "Yêu cầu này không chấp nhận dữ liệu trong body."
    ),

    INVALID_ROLE_FILTER(
            HttpStatus.BAD_REQUEST,
            "Vai trò lọc đơn hàng không hợp lệ."
    ),

    INVALID_ORDER_ID(
            HttpStatus.BAD_REQUEST,
            "ID đơn hàng không hợp lệ."
    ),

    ORDER_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy đơn hàng."
    ),

    OTP_INVALID_OR_EXPIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mã xác minh không hợp lệ hoặc đã hết hạn."
    ),


    NEW_PASSWORD_SAME_AS_CURRENT(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mật khẩu mới không được trùng với mật khẩu hiện tại."
    ),



    CURRENT_PASSWORD_INCORRECT(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mật khẩu hiện tại không chính xác."
    ),


    LISTING_NOT_HIDEABLE(
            HttpStatus.CONFLICT,
            "Trạng thái bài đăng không cho phép ẩn."
    ),

    USER_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy người dùng."
    ),

    LISTING_NOT_RESTORABLE(
            HttpStatus.CONFLICT,
            "Bài đăng chưa đủ điều kiện khôi phục."
    ),



    NOT_REQUEST_BUYER(
            HttpStatus.FORBIDDEN,
            "Bạn không phải người gửi yêu cầu mua này."
    ),

    PURCHASE_REQUEST_ALREADY_ACCEPTED(
            HttpStatus.CONFLICT,
            "Yêu cầu mua đã được chấp nhận. Vui lòng sử dụng chức năng hủy đơn hàng."
    ),


    ORDER_NOT_CANCELLABLE(
            HttpStatus.CONFLICT,
            "Trạng thái đơn hàng không cho phép hủy."
    ),

    SELLER_CANNOT_CANCEL_IN_TRANSIT(
            HttpStatus.FORBIDDEN,
            "Người bán không thể hủy đơn đang vận chuyển."
    ),

    CANCELLATION_ALREADY_PENDING(
            HttpStatus.CONFLICT,
            "Đã có yêu cầu hủy với lý do khác đang chờ xử lý."
    ),


    INVALID_STATUS_FILTER(
            HttpStatus.BAD_REQUEST,
            "Trạng thái lọc không hợp lệ."
    ),

    ORDER_NOT_READY_FOR_PICKUP(
            HttpStatus.CONFLICT,
            "Đơn hàng không ở trạng thái chờ tiếp nhận hợp lệ."
    ),

    PICKUP_ALREADY_RECORDED(
            HttpStatus.CONFLICT,
            "Đơn hàng đã ghi nhận thời điểm tiếp nhận khác."
    ),

    PICKUP_TIME_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Thời điểm tiếp nhận không hợp lệ."
    ),

    PICKUP_DEADLINE_EXPIRED(
            HttpStatus.CONFLICT,
            "Thời điểm tiếp nhận đã quá hạn."
    ),


    ORDER_NOT_READY_FOR_DELIVERY(
            HttpStatus.CONFLICT,
            "Đơn hàng chưa đủ điều kiện xác nhận giao."
    ),

    DELIVERY_TIME_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Thời điểm giao hàng không hợp lệ."
    ),

    DELIVERY_ALREADY_RECORDED(
            HttpStatus.CONFLICT,
            "Đơn hàng đã ghi nhận thời điểm giao khác."
    ),

    DELIVERY_HAS_PENDING_CANCELLATION(
            HttpStatus.CONFLICT,
            "Đơn hàng đang có yêu cầu hủy chờ chuyển hoàn."
    ),

    ONLY_BUYER_CAN_RETURN(
            HttpStatus.FORBIDDEN,
            "Chỉ người mua của đơn mới được yêu cầu trả hàng."
    ),

    RETURN_REQUEST_ALREADY_EXISTS(
            HttpStatus.CONFLICT,
            "Đơn hàng đã có yêu cầu trả hàng."
    ),

    ORDER_NOT_ELIGIBLE_FOR_RETURN(
            HttpStatus.CONFLICT,
            "Đơn hàng chưa đủ điều kiện trả hàng."
    ),

    RETURN_REQUEST_WINDOW_EXPIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Đã quá thời hạn gửi yêu cầu trả hàng."
    ),

    INVALID_RETURN_EVIDENCE(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Hình ảnh bằng chứng trả hàng không hợp lệ."
    ),

    RETURN_REQUEST_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy yêu cầu trả hàng."
    ),

    RETURN_NOT_PENDING(
            HttpStatus.CONFLICT,
            "Yêu cầu trả hàng không còn ở trạng thái chờ xử lý."
    ),

    RETURN_NOT_AWAITING_HANDOVER(
            HttpStatus.CONFLICT,
            "Yêu cầu trả hàng chưa đủ điều kiện ghi nhận bàn giao."
    ),

    RETURN_HANDOVER_DEADLINE_EXPIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Thời điểm bàn giao thực tế vượt quá hạn cho phép."
    ),

    RETURN_HANDOVER_TIME_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Thời điểm bàn giao hàng trả không hợp lệ."
    ),

    COD_NOT_HELD(
            HttpStatus.CONFLICT,
            "COD không ở trạng thái đang giữ."
    ),

    RETURN_NOT_RETURNING(
            HttpStatus.CONFLICT,
            "Yêu cầu trả hàng chưa ở trạng thái đang chuyển hoàn."
    ),

    RETURN_RECEIPT_TIME_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Thời điểm người bán nhận hàng trả không hợp lệ."
    ),

    COD_ALREADY_SETTLED(
            HttpStatus.CONFLICT,
            "COD đã được quyết toán, không thể hoàn trực tiếp."
    ),

    RETURN_LISTING_STATE_INVALID(
            HttpStatus.CONFLICT,
            "Trạng thái bài đăng không phù hợp để hoàn tất trả hàng."
    ),

    ONLY_BUYER_CAN_CONFIRM(
            HttpStatus.FORBIDDEN,
            "Chỉ người mua của đơn hàng được xác nhận hoàn thành."
    ),

    ORDER_NOT_DELIVERED(
            HttpStatus.CONFLICT,
            "Đơn hàng chưa được giao thành công hoặc không thể xác nhận."
    ),

    ORDER_HAS_ACTIVE_RETURN(
            HttpStatus.CONFLICT,
            "Đơn hàng đang có yêu cầu trả hàng chưa kết thúc."
    ),

    ORDER_NOT_COMPLETABLE(
            HttpStatus.CONFLICT,
            "Đơn hàng không đủ điều kiện hoàn thành."
    ),

    RETURN_SHIPPING_DELIVERY_CONFLICT(
            HttpStatus.CONFLICT,
            "Đơn hàng đã có dấu hiệu giao thành công hoặc thu COD, không thể hủy theo luồng chuyển hoàn."
    ),

    RETURN_SHIPPING_NOT_READY(
            HttpStatus.CONFLICT,
            "Đơn hàng chưa đủ điều kiện hoàn tất chuyển hoàn."
    ),

    RETURN_SHIPPING_CANCEL_BASIS_MISSING(
            HttpStatus.CONFLICT,
            "Không tìm thấy căn cứ hủy khi đang vận chuyển."
    ),

    RETURN_SHIPPING_TIME_INVALID(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Thời điểm người bán nhận lại hàng không hợp lệ."
    ),

    RETURN_SHIPPING_ALREADY_COMPLETED(
            HttpStatus.CONFLICT,
            "Đã ghi nhận chuyển hoàn với thời điểm khác."
    ),

    LISTING_ALREADY_ADMIN_HIDDEN(
            HttpStatus.CONFLICT,
            "Bài đăng đã bị ADMIN ẩn với một lý do khác."
    ),

    LISTING_ALREADY_DELETED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Không thể kiểm duyệt bài đã bị xóa."
    ),

    MODERATION_REASON_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Phải nhập lý do kiểm duyệt."
    ),

    MODERATION_CONCURRENT_CHANGE(
            HttpStatus.CONFLICT,
            "Trạng thái giao dịch vừa thay đổi. "
                    + "Vui lòng thử lại."
    ),

    CANNOT_RESTRICT_SELF(
            HttpStatus.FORBIDDEN,
            "Không thể hạn chế chính tài khoản của mình."
    ),

    USER_ALREADY_RESTRICTED(
            HttpStatus.CONFLICT,
            "Tài khoản đã bị hạn chế."
    ),

    INVALID_RESTRICTION_TARGET(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Tài khoản không đủ điều kiện để hạn chế."
    ),

    RESTRICTION_REASON_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Phải nhập lý do hạn chế tài khoản."
    ),

    INVALID_USER_ID(
            HttpStatus.BAD_REQUEST,
            "Mã người dùng không hợp lệ."
    ),

    INVALID_RESTRICTION_ID(
            HttpStatus.BAD_REQUEST,
            "Mã hạn chế tài khoản không hợp lệ."
    ),

    RESTRICTION_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy lịch sử hạn chế."
    ),

    PENDING_USER_REPORTS_EXIST(
            HttpStatus.CONFLICT,
            "Tài khoản còn báo cáo vi phạm "
                    + "đang chờ xử lý, chưa thể gỡ hạn chế."
    ),

    RESTRICTION_ALREADY_RELEASED(
            HttpStatus.CONFLICT,
            "Hạn chế này đã được gỡ trước đó."
    ),

    RELEASE_REASON_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Phải nhập lý do gỡ hạn chế."
    ),

    RESTRICTION_STATE_CONFLICT(
            HttpStatus.CONFLICT,
            "Trạng thái tài khoản không khớp "
                    + "với lịch sử hạn chế đang hiệu lực."
    ),

    ONLY_BUYER_CAN_PAY(
            HttpStatus.FORBIDDEN,
            "Chỉ người mua của đơn hàng" +
                    " mới được thanh toán."),

    ORDER_NOT_PENDING_PAYMENT(
            HttpStatus.CONFLICT,
            "Đơn hàng không ở trạng thái chờ thanh toán."),

    PAYMENT_EXPIRED(HttpStatus.CONFLICT,
            "Đơn hàng đã hết thời hạn thanh toán."),

    ACTIVE_ORDER_EXISTS(
            HttpStatus.CONFLICT,
   "Bài đăng đang có đơn hàng xử lý, không thể đánh dấu đã bán."
    ),

    LISTING_NOT_MARKABLE_SOLD(
            HttpStatus.CONFLICT,
   "Trạng thái bài đăng không cho phép đánh dấu đã bán."
    ),

    LISTING_NOT_ADMIN_HIDDEN(
            HttpStatus.CONFLICT,
            "Bài đăng hiện không bị ADMIN ẩn."
    ),

    INVALID_CATEGORY_ID(
            HttpStatus.BAD_REQUEST,
            "Mã danh mục không hợp lệ."
    ),
    CATEGORY_INVALID_NAME(
            HttpStatus.BAD_REQUEST,
            "Tên danh mục phải từ 1 đến 120 ký tự và không được để trống."
    ),
    CATEGORY_INVALID_STATUS(
            HttpStatus.BAD_REQUEST,
            "Trạng thái danh mục chỉ chấp nhận ACTIVE hoặc INACTIVE."
    ),
    CATEGORY_PATCH_EMPTY(
            HttpStatus.BAD_REQUEST,
            "Vui lòng cung cấp ít nhất một trường cần cập nhật (name hoặc status)."
    ),
    CATEGORY_DUPLICATE_NAME(
            HttpStatus.CONFLICT,
            "Tên danh mục đã tồn tại."
    ),
    INVALID_CATEGORY_STATUS_FILTER(
            HttpStatus.BAD_REQUEST,
            "Bộ lọc trạng thái danh mục không hợp lệ."
    ),
    UNSUPPORTED_STATISTICS_FILTER(
            HttpStatus.BAD_REQUEST,
            "Thống kê chỉ hỗ trợ dữ liệu toàn thời gian và không nhận tham số lọc."
    ),
    REPORT_TYPE_INVALID(
            HttpStatus.BAD_REQUEST,
            "Loại phản ánh chỉ chấp nhận USER_REPORT hoặc ORDER_COMPLAINT."
    ),
    INVALID_REPORT_ID(
            HttpStatus.BAD_REQUEST,
            "Mã phản ánh không hợp lệ."
    ),
    REPORT_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy báo cáo hoặc khiếu nại."
    ),
    REPORTED_USER_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy người dùng bị báo cáo."
    ),
    CANNOT_REPORT_SELF(
            HttpStatus.FORBIDDEN,
            "Bạn không thể tự báo cáo chính mình."
    ),
    REPORT_ALREADY_PENDING(
            HttpStatus.CONFLICT,
            "Bạn đã có phản ánh đang chờ xử lý cho đối tượng này."
    ),
    REPORT_EVIDENCE_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Báo cáo người dùng phải có nội dung mô tả hoặc ít nhất một ảnh chứng cứ."
    ),
    COMPLAINT_CONTENT_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Khiếu nại đơn hàng bắt buộc phải có nội dung mô tả."
    ),
    INVALID_REPORTED_USER(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Người bị phản ánh phải là bên còn lại của đơn hàng."
    ),
    EVIDENCE_LIMIT_EXCEEDED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Chỉ được đính kèm tối đa 5 ảnh chứng cứ."
    ),
    REPORT_ALREADY_RESOLVED(
            HttpStatus.CONFLICT,
            "Phản ánh này đã được giải quyết với kết quả khác."
    ),
    RESOLUTION_REASON_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Phải nhập lý do giải quyết phản ánh."
    ),
    INVALID_RESOLUTION_ACTION(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Kết quả giải quyết chỉ chấp nhận IGNORE hoặc RESTRICT_USER."
    ),
    TARGET_USER_REQUIRED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Phải chỉ định người dùng bị hạn chế khi chọn RESTRICT_USER."
    ),
    TARGET_USER_MISMATCH(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Người dùng được chỉ định không khớp với đối tượng của phản ánh."
    ),
    TARGET_NOT_ORDER_PARTICIPANT(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Người bị hạn chế phải là bên còn lại của đơn hàng."
    ),

    INVALID_CURSOR(
            HttpStatus.BAD_REQUEST,
            "Con trỏ phân trang không hợp lệ."
    ),
    INVALID_LIMIT(
            HttpStatus.BAD_REQUEST,
            "Tham số giới hạn số lượng không hợp lệ."
    ),
    INVALID_CONVERSATION_ID(
            HttpStatus.BAD_REQUEST,
            "Mã hội thoại không hợp lệ."
    ),
    INVALID_MESSAGE_ID(
            HttpStatus.BAD_REQUEST,
            "Mã tin nhắn không hợp lệ."
    ),
    INVALID_CLIENT_MESSAGE_ID(
            HttpStatus.BAD_REQUEST,
            "clientMessageId phải là chuỗi UUID hợp lệ."
    ),
    INVALID_TARGET(
            HttpStatus.BAD_REQUEST,
            "Phải cung cấp chính xác một trong hai trường recipientId hoặc conversationId."
    ),
    CHAT_FORBIDDEN(
            HttpStatus.FORBIDDEN,
            "Hiện không thể gửi tin nhắn trong hội thoại này."
    ),
    CONVERSATION_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy hội thoại."
    ),
    RECIPIENT_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy người nhận."
    ),
    MESSAGE_NOT_IN_CONVERSATION(
            HttpStatus.NOT_FOUND,
            "Tin nhắn không thuộc hội thoại này."
    ),
    CLIENT_MESSAGE_ID_REUSED(
            HttpStatus.CONFLICT,
            "clientMessageId đã được sử dụng cho một tin nhắn khác."
    ),
    SELF_CHAT_NOT_ALLOWED(
            HttpStatus.FORBIDDEN,
            "Bạn không thể nhắn tin cho chính mình."
    ),
    MESSAGE_EMPTY(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Tin nhắn phải có nội dung văn bản, hình ảnh hoặc thẻ sản phẩm."
    ),
    MESSAGE_TOO_LONG(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Nội dung tin nhắn không được vượt quá 2000 ký tự."
    ),
    TOO_MANY_IMAGES(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Mỗi tin nhắn chỉ được đính kèm tối đa 5 ảnh."
    ),
    LISTING_NOT_SHAREABLE(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Bài đăng hiện không khả dụng để chia sẻ trong tin nhắn."
    ),

    INVALID_NOTIFICATION_ID(
            HttpStatus.BAD_REQUEST,
            "Mã thông báo không hợp lệ."
    ),
    NOTIFICATION_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy thông báo."
    ),

    LOCATION_NOT_SUPPORTED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Khu vực chưa nằm trong phạm vi phục vụ (102 phường/xã TP.HCM)."
    ),
    CONTACT_INFO_NOT_ALLOWED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Không được chia sẻ thông tin liên hệ hoặc địa chỉ chi tiết ngoài hệ thống."
    ),
    NEGOTIATION_NOT_ALLOWED(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Người bán không cho phép trả giá cho sản phẩm này. Vui lòng mua đúng giá niêm yết."
    ),
    INVALID_SELLER_RETURN_ACTION(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Hành động phản hồi trả hàng chỉ chấp nhận AGREE hoặc DISPUTE."
    ),
    RETURN_AWAITING_SELLER_RESPONSE(
            HttpStatus.CONFLICT,
            "Yêu cầu trả hàng đang trong thời gian chờ người bán phản hồi."
    ),
    RETURN_SELLER_RESPONSE_CLOSED(
            HttpStatus.CONFLICT,
            "Yêu cầu trả hàng không còn ở trạng thái chờ người bán phản hồi hoặc đã quá hạn."
    ),
    ORDER_NOT_SETTLABLE(
            HttpStatus.CONFLICT,
            "Đơn hàng chưa đủ điều kiện quyết toán COD."
    ),
    OFFERED_PRICE_EXCEEDS_LISTED_PRICE(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Giá đề xuất không được cao hơn giá niêm yết của sản phẩm."
    ),
    SELLER_CANNOT_CANCEL_PENDING_PAYMENT(
            HttpStatus.FORBIDDEN,
            "Người bán không thể hủy đơn hàng đang chờ người mua thanh toán trực tuyến."
    ),

    METHOD_NOT_ALLOWED(
            HttpStatus.METHOD_NOT_ALLOWED,
            "Phương thức HTTP không được hỗ trợ cho đường dẫn này."
    ),
    UNSUPPORTED_MEDIA_TYPE(
            HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            "Định dạng nội dung yêu cầu không được hỗ trợ."
    ),
    RESOURCE_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "Không tìm thấy đường dẫn hoặc tài nguyên yêu cầu."
    ),
    DATA_CONFLICT(
            HttpStatus.CONFLICT,
            "Dữ liệu bị xung đột hoặc vi phạm ràng buộc hệ thống."
    ),
    INTERNAL_SERVER_ERROR(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "Đã xảy ra lỗi hệ thống. Vui lòng thử lại sau."
    ),

    INVALID_VIDEO(
            HttpStatus.BAD_REQUEST,
            "Video không hợp lệ hoặc định dạng không được hỗ trợ."
    ),
    VIDEO_TOO_LARGE(
            HttpStatus.PAYLOAD_TOO_LARGE,
            "Video vượt quá dung lượng cho phép."
    ),
    VIDEO_TOO_LONG(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "Video vượt quá thời lượng cho phép (phải dưới 30 giây)."
    );


    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }

}
