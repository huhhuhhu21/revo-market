package com.revo.backend.ai.service;

import com.revo.backend.ai.dto.ListingSuggestionRequest;
import com.revo.backend.ai.dto.ListingSuggestionResponse;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.category.entity.Category;
import com.revo.backend.category.repository.CategoryRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;
import com.revo.backend.listing.repository.ListingImageRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.media.service.MediaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Constructor;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AiSuggestionUpgradeTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private UserRepository userRepository;
    private CategoryRepository categoryRepository;
    private ListingRepository listingRepository;
    private ListingImageRepository imageRepository;
    private MediaService mediaService;
    private DeepSeekSuggestionClient parserClient;
    private DeepSeekSuggestionClient mockedClient;
    private AiSuggestionService aiSuggestionService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        listingRepository = mock(ListingRepository.class);
        imageRepository = mock(ListingImageRepository.class);
        mediaService = mock(MediaService.class);
        parserClient = new DeepSeekSuggestionClient(jsonMapper, "test-key", "deepseek-flash");
        mockedClient = mock(DeepSeekSuggestionClient.class);

        aiSuggestionService = new AiSuggestionService(
                userRepository,
                categoryRepository,
                listingRepository,
                imageRepository,
                mediaService,
                mockedClient,
                new ContactLeakFilter()
        );

        User activeUser = makeUser(10L);
        Category electronics = makeCategory(1L, "Điện tử");
        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));
        when(categoryRepository.findByStatusOrderByNameAsc(CategoryStatus.ACTIVE))
                .thenReturn(List.of(electronics));
    }

    @Test
    void buildRequestBodyIncludesAll12StrictSchemaFieldsAndVietnamDate() throws Exception {
        LocalDate todayVn = LocalDate.of(2026, 12, 23);
        Map<String, Object> body = parserClient.buildRequestBody(
                "Tai nghe Sony còn bảo hành 6 tháng",
                List.of(),
                "1 - Điện tử\n",
                todayVn
        );

        JsonNode root = jsonMapper.readTree(jsonMapper.writeValueAsString(body));

        String inputText = root.get("input").get(0).get("content").get(0).get("text").stringValue();
        assertTrue(inputText.contains("Ngày hiện tại (GMT+7): 2026-12-23"));

        JsonNode format = root.get("text").get("format");
        assertTrue(format.get("strict").booleanValue());
        JsonNode schema = format.get("schema");
        assertFalse(schema.get("additionalProperties").booleanValue());

        List<String> expectedFields = List.of(
                "title", "categoryId", "listedPrice", "itemCondition",
                "conditionGrade", "brand", "warrantyType", "warrantyUntil",
                "includedAccessories", "hasDefects", "knownDefects", "allowNegotiation"
        );
        JsonNode properties = schema.get("properties");
        JsonNode required = schema.get("required");
        assertEquals(12, properties.size());
        assertEquals(12, required.size());
        for (String field : expectedFields) {
            assertTrue(properties.has(field), "Missing property in schema: " + field);
        }
    }

    @Test
    void returnsAll12ValidFieldsAndSerializesEnumsAndIsoDate() throws Exception {
        LocalDate futureDate = LocalDate.now(ZoneOffset.UTC).plusMonths(6);
        String innerJson = String.format("""
                {
                  "title": "Tai nghe Sony WH-1000XM5 đen",
                  "categoryId": 1,
                  "listedPrice": 4500000,
                  "itemCondition": "USED",
                  "conditionGrade": "LIKE_NEW",
                  "brand": "  Sony  ",
                  "warrantyType": "MANUFACTURER",
                  "warrantyUntil": "%s",
                  "includedAccessories": "Hộp đựng và cáp sạc",
                  "hasDefects": true,
                  "knownDefects": "Xước nhẹ ở phần chụp tai trái",
                  "allowNegotiation": true
                }
                """, futureDate);

        DeepSeekSuggestionClient.RawSuggestion raw = parserClient.parseResponse(wrapResponsesApi(innerJson));
        when(mockedClient.suggest(anyString(), any(), anyString())).thenReturn(raw);

        ListingSuggestionResponse res = aiSuggestionService.suggest(
                10L,
                new ListingSuggestionRequest("Tai nghe Sony XM5 cũ, giá 4tr5, còn BH hãng 6 tháng", List.of(), null)
        );

        assertEquals("Tai nghe Sony WH-1000XM5 đen", res.suggestedTitle());
        assertEquals(1L, res.suggestedCategory().id());
        assertEquals("Điện tử", res.suggestedCategory().name());
        assertEquals(4_500_000L, res.listedPrice());
        assertEquals(ItemCondition.USED, res.itemCondition());
        assertEquals(ConditionGrade.LIKE_NEW, res.conditionGrade());
        assertEquals("Sony", res.brand());
        assertEquals(WarrantyType.MANUFACTURER, res.warrantyType());
        assertEquals(futureDate, res.warrantyUntil());
        assertEquals("Hộp đựng và cáp sạc", res.includedAccessories());
        assertEquals(Boolean.TRUE, res.hasDefects());
        assertEquals("Xước nhẹ ở phần chụp tai trái", res.knownDefects());
        assertEquals(Boolean.TRUE, res.allowNegotiation());
        assertTrue(res.warnings().isEmpty());

        // Đảm bảo tương thích JSON 100% cho Flutter client
        JsonNode json = jsonMapper.readTree(jsonMapper.writeValueAsString(res));
        assertEquals("USED", json.get("itemCondition").stringValue());
        assertEquals("LIKE_NEW", json.get("conditionGrade").stringValue());
        assertEquals("MANUFACTURER", json.get("warrantyType").stringValue());
        assertEquals(futureDate.toString(), json.get("warrantyUntil").stringValue());
        assertTrue(json.get("hasDefects").booleanValue());
        assertTrue(json.get("allowNegotiation").booleanValue());
    }

    @Test
    void softDegradesNegativePriceMismatchedGradePastWarrantyEmptyDefectAndContactLeaks() throws Exception {
        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        String innerJson = String.format("""
                {
                  "title": "Laptop Dell XPS 13 nhắn zalo 0912345678",
                  "categoryId": 1,
                  "listedPrice": -1500000,
                  "itemCondition": "NEW",
                  "conditionGrade": "LIKE_NEW",
                  "brand": "Dell zalo 0912345678",
                  "warrantyType": "SHOP",
                  "warrantyUntil": "%s",
                  "includedAccessories": "Sạc cáp, xem hàng ở số nhà 45 Lê Lợi",
                  "hasDefects": true,
                  "knownDefects": "   ",
                  "allowNegotiation": false
                }
                """, yesterday);

        DeepSeekSuggestionClient.RawSuggestion raw = parserClient.parseResponse(wrapResponsesApi(innerJson));
        when(mockedClient.suggest(anyString(), any(), anyString())).thenReturn(raw);

        ListingSuggestionResponse res = aiSuggestionService.suggest(
                10L,
                new ListingSuggestionRequest("Bán laptop Dell mới", List.of(), null)
        );

        // Không ném 503; trả 200 OK kèm hạ null cho các trường sai/vi phạm + warnings
        assertEquals("Laptop Dell XPS 13 nhắn zalo 0912345678", res.suggestedTitle());
        assertEquals(1L, res.suggestedCategory().id());
        assertNull(res.listedPrice());
        assertEquals(ItemCondition.NEW, res.itemCondition());
        assertNull(res.conditionGrade()); // NEW không đi với LIKE_NEW
        assertNull(res.brand()); // Dính ContactLeakFilter
        assertEquals(WarrantyType.SHOP, res.warrantyType());
        assertNull(res.warrantyUntil()); // Ngày quá khứ bị hạ null
        assertNull(res.includedAccessories()); // Dính ContactLeakFilter (địa chỉ chi tiết)
        assertNull(res.hasDefects()); // hasDefects=true nhưng knownDefects rỗng -> hạ null
        assertNull(res.knownDefects());
        assertEquals(Boolean.FALSE, res.allowNegotiation());
        assertTrue(res.warnings().size() >= 6, "Expected warnings for all degraded fields, got: " + res.warnings());
    }

    @Test
    void enforcesCrossFieldRulesForUsedUnopenedNoneWarrantyFalseDefectsAndWrongJsonTypes() throws Exception {
        LocalDate futureDate = LocalDate.now(ZoneOffset.UTC).plusDays(90);

        // 1. USED + UNOPENED, warrantyType = NONE + future warrantyUntil, hasDefects = false + knownDefects
        String innerJson1 = String.format("""
                {
                  "title": "iPhone 14 Pro 256GB",
                  "categoryId": 1,
                  "listedPrice": 15000000,
                  "itemCondition": "USED",
                  "conditionGrade": "UNOPENED",
                  "brand": "Apple",
                  "warrantyType": "NONE",
                  "warrantyUntil": "%s",
                  "includedAccessories": "Cáp sạc",
                  "hasDefects": false,
                  "knownDefects": "Không lỗi nhưng model vẫn ghi text",
                  "allowNegotiation": null
                }
                """, futureDate);

        when(mockedClient.suggest(anyString(), any(), anyString()))
                .thenReturn(parserClient.parseResponse(wrapResponsesApi(innerJson1)));

        ListingSuggestionResponse res1 = aiSuggestionService.suggest(
                10L,
                new ListingSuggestionRequest("iPhone 14 Pro hết bảo hành, không lỗi", List.of(), null)
        );

        assertEquals(ItemCondition.USED, res1.itemCondition());
        assertNull(res1.conditionGrade());
        assertEquals(WarrantyType.NONE, res1.warrantyType());
        assertNull(res1.warrantyUntil());
        assertEquals(Boolean.FALSE, res1.hasDefects());
        assertNull(res1.knownDefects());
        assertNull(res1.allowNegotiation());
        assertEquals(2, res1.warnings().size());

        // 2. Các trường sai kiểu JSON (số/chuỗi lẫn lộn) vẫn hạ lỗi mềm, không ném 503
        String innerJson2 = """
                {
                  "title": "Bàn phím cơ Keychron K2",
                  "categoryId": "abc",
                  "listedPrice": "1 triệu",
                  "itemCondition": 123,
                  "conditionGrade": "GOOD",
                  "brand": 999,
                  "warrantyType": true,
                  "warrantyUntil": 20270101,
                  "includedAccessories": [],
                  "hasDefects": "yes",
                  "knownDefects": {},
                  "allowNegotiation": "no"
                }
                """;
        when(mockedClient.suggest(anyString(), any(), anyString()))
                .thenReturn(parserClient.parseResponse(wrapResponsesApi(innerJson2)));

        ListingSuggestionResponse res2 = aiSuggestionService.suggest(
                10L,
                new ListingSuggestionRequest("Bán bàn phím cơ", List.of(), null)
        );

        assertEquals("Bàn phím cơ Keychron K2", res2.suggestedTitle());
        assertNull(res2.suggestedCategory());
        assertNull(res2.listedPrice());
        assertNull(res2.itemCondition());
        assertNull(res2.conditionGrade()); // itemCondition == null -> hạ conditionGrade == null
        assertNull(res2.brand());
        assertNull(res2.warrantyType());
        assertNull(res2.warrantyUntil());
        assertNull(res2.includedAccessories());
        assertNull(res2.hasDefects());
        assertNull(res2.knownDefects());
        assertNull(res2.allowNegotiation());
        assertTrue(res2.warnings().size() >= 8);
    }

    @Test
    void stillThrowsAiUnavailableWhenJsonInvalidOrTitleMissingOrBlank() throws Exception {
        // Thiếu title -> 503 AI_UNAVAILABLE
        JsonNode missingTitle = wrapResponsesApi("{\"categoryId\":1}");
        BusinessException missingEx = assertThrows(
                BusinessException.class,
                () -> parserClient.parseResponse(missingTitle)
        );
        assertEquals(ErrorCode.AI_UNAVAILABLE, missingEx.getErrorCode());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, missingEx.getErrorCode().getHttpStatus());

        // Title rỗng -> AiSuggestionService ném 503 AI_UNAVAILABLE
        DeepSeekSuggestionClient.RawSuggestion blankTitleRaw =
                parserClient.parseResponse(wrapResponsesApi("{\"title\":\"   \"}"));
        when(mockedClient.suggest(anyString(), any(), anyString())).thenReturn(blankTitleRaw);

        BusinessException blankEx = assertThrows(
                BusinessException.class,
                () -> aiSuggestionService.suggest(10L, new ListingSuggestionRequest("Mô tả", List.of(), null))
        );
        assertEquals(ErrorCode.AI_UNAVAILABLE, blankEx.getErrorCode());

        // Status != completed -> 503 AI_UNAVAILABLE
        JsonNode incomplete = jsonMapper.readTree("{\"status\":\"incomplete\",\"output\":[]}");
        BusinessException statusEx = assertThrows(
                BusinessException.class,
                () -> parserClient.parseResponse(incomplete)
        );
        assertEquals(ErrorCode.AI_UNAVAILABLE, statusEx.getErrorCode());
    }

    private JsonNode wrapResponsesApi(String innerJson) throws Exception {
        String envelope = jsonMapper.writeValueAsString(Map.of(
                "status", "completed",
                "output", List.of(
                        Map.of(
                                "content", List.of(
                                        Map.of(
                                                "type", "output_text",
                                                "text", innerJson
                                        )
                                )
                        )
                )
        ));
        return jsonMapper.readTree(envelope);
    }

    private static User makeUser(Long id) {
        User user = instantiate(User.class);
        ReflectionTestUtils.setField(user, "id", id);
        ReflectionTestUtils.setField(user, "role", User.Role.USER);
        ReflectionTestUtils.setField(user, "status", User.Status.ACTIVE);
        ReflectionTestUtils.setField(user, "emailVerified", true);
        ReflectionTestUtils.setField(user, "phone", "0912345678");
        ReflectionTestUtils.setField(user, "phoneVerified", true);
        ReflectionTestUtils.setField(user, "fullName", "Test User");
        return user;
    }

    private static Category makeCategory(Long id, String name) {
        Category category = instantiate(Category.class);
        ReflectionTestUtils.setField(category, "id", id);
        ReflectionTestUtils.setField(category, "name", name);
        ReflectionTestUtils.setField(category, "status", CategoryStatus.ACTIVE);
        return category;
    }

    private static <T> T instantiate(Class<T> type) {
        try {
            Constructor<T> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
