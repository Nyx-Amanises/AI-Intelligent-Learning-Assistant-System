package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.dto.wrongquestion.WrongQuestionPageQuery;
import com.aiassistant.learning.entity.PracticeAnswer;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.mapper.WrongQuestionMapper;
import com.aiassistant.learning.service.PracticeService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionKnowledgePointVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisXMLLanguageDriver;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.ibatis.mapping.SqlSource;
import org.apache.ibatis.session.Configuration;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** 真实执行错题分页、快照读取和分组统计 SQL。只有 MySQL 的 JSON_TABLE 使用 H2 函数模拟。 */
public class WrongQuestionDatabaseTest {
    private static final long USER_ID = 7L;
    private JdbcTemplate jdbc;
    private WrongQuestionServiceImpl service;
    private PracticeSessionMapper sessions;
    private PracticeAnswerMapper answers;
    private StudyMaterialService materials;
    private QuestionItemMapper questions;
    private QuestionSetMapper questionSets;

    @BeforeEach
    void createDatabase() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:wrong_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(db);
        MybatisConfiguration config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.setDefaultScriptingLanguage(H2Language.class);
        jdbc.execute("CREATE ALIAS snapshot_match FOR \"" + getClass().getName() + ".snapshotMatch\"");
        jdbc.execute("""
                CREATE TABLE practice_session (
                  id BIGINT PRIMARY KEY, user_id BIGINT, material_id BIGINT, question_set_id BIGINT,
                  generation_mode VARCHAR(20), session_name VARCHAR(200), session_status VARCHAR(20),
                  total_questions INT, total_score INT, question_snapshot_json LONGTEXT
                )
                """);
        jdbc.execute("""
                CREATE TABLE practice_answer (
                  id BIGINT PRIMARY KEY, session_id BIGINT, question_id BIGINT, user_answer LONGTEXT,
                  is_correct INT, obtained_score INT, review_mode VARCHAR(20), review_comment VARCHAR(1000),
                  score_snapshot INT, knowledge_point_snapshot VARCHAR(200), question_type_snapshot VARCHAR(20),
                  marked_wrong INT, answer_time TIMESTAMP, created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        jdbc.execute("""
                CREATE TABLE question_item (
                  id BIGINT PRIMARY KEY, question_set_id BIGINT, question_type VARCHAR(20), knowledge_point VARCHAR(200),
                  stem_text TEXT, option_a VARCHAR(500), option_b VARCHAR(500), option_c VARCHAR(500), option_d VARCHAR(500),
                  correct_answer TEXT, answer_analysis TEXT, difficulty_level INT, score INT, sort_no INT,
                  created_at TIMESTAMP, updated_at TIMESTAMP
                )
                """);
        for (String table : List.of("question_set", "study_material")) {
            jdbc.execute("CREATE TABLE " + table +
                    " (id BIGINT PRIMARY KEY, user_id BIGINT, title VARCHAR(200), deleted INT DEFAULT 0)");
        }
        var migration = new ClassPathResource("db/migration/V54__index_wrong_question_queries.sql");
        new ResourceDatabasePopulator(migration).execute(db);
        config.addMapper(WrongQuestionMapper.class);
        config.addMapper(PracticeSessionMapper.class);
        config.addMapper(PracticeAnswerMapper.class);
        config.addMapper(QuestionItemMapper.class);
        config.addMapper(QuestionSetMapper.class);
        config.addMapper(StudyMaterialMapper.class);
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(config);
        factory.setDataSource(db);
        var sql = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
        sessions = spy(sql.getMapper(PracticeSessionMapper.class));
        answers = spy(sql.getMapper(PracticeAnswerMapper.class));
        questions = spy(sql.getMapper(QuestionItemMapper.class));
        questionSets = spy(sql.getMapper(QuestionSetMapper.class));
        materials = mock(StudyMaterialService.class);
        when(materials.list(org.mockito.ArgumentMatchers.<Wrapper<StudyMaterial>>any())).thenAnswer(call ->
                sql.getMapper(StudyMaterialMapper.class).selectList(call.getArgument(0)));
        service = new WrongQuestionServiceImpl(answers, sessions, questions, questionSets, materials,
                mock(PracticeService.class), sql.getMapper(WrongQuestionMapper.class));
    }

    public static class H2Language extends MybatisXMLLanguageDriver {
        @Override
        public SqlSource createSqlSource(Configuration configuration, String script, Class<?> parameterType) {
            return super.createSqlSource(configuration, script.replace(WrongQuestionMapper.SNAPSHOT_STEM_MATCH,
                    "snapshot_match(s.question_snapshot_json, a.question_id, #{filter.keyword})"), parameterType);
        }
    }

    public static boolean snapshotMatch(String json, Long id, String keyword) throws Exception {
        if (json == null) return false;
        for (var q : new ObjectMapper().readTree(json)) {
            if (q.get("id").asLong() == id && q.path("stemText").asText().toLowerCase(Locale.ROOT).contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private void installBook(List<PracticeSession> storedSessions, List<PracticeAnswer> storedAnswers,
                             List<QuestionItem> storedQuestions) {
        for (PracticeSession session : storedSessions) {
            jdbc.update("""
                    INSERT INTO practice_session (id,user_id,material_id,question_set_id,generation_mode,session_name,
                        session_status,total_questions,total_score,question_snapshot_json) VALUES (?,?,?,?,?,?,?,?,?,?)
                    """, session.getId(), session.getUserId(), session.getMaterialId(), session.getQuestionSetId(),
                    session.getGenerationMode(), session.getSessionName(), session.getSessionStatus(),
                    session.getTotalQuestions(), session.getTotalScore(), session.getQuestionSnapshotJson());
        }
        for (PracticeAnswer a : storedAnswers) {
            jdbc.update("""
                    INSERT INTO practice_answer (id,session_id,question_id,user_answer,obtained_score,marked_wrong,
                        answer_time,score_snapshot,question_type_snapshot,knowledge_point_snapshot)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    """, a.getId(), a.getSessionId(), a.getQuestionId(), a.getUserAnswer(), a.getObtainedScore(),
                    a.getMarkedWrong(), a.getAnswerTime(), a.getScoreSnapshot(), a.getQuestionTypeSnapshot(),
                    a.getKnowledgePointSnapshot());
        }
        for (QuestionItem q : storedQuestions) {
            jdbc.update("INSERT INTO question_item (id,question_type,knowledge_point,stem_text) VALUES (?,?,?,?)",
                    q.getId(), q.getQuestionType(), q.getKnowledgePoint(), q.getStemText());
        }
    }

    @Test
    void currentPageOnlyLoadsItsSessionsAndStatisticsNeverLoadFullDetails() {
        var records = new ArrayList<PracticeAnswer>();
        var pages = new ArrayList<PracticeSession>();
        for (long i = 1; i <= 120; i++) {
            var answer = bookAnswer(i, i, 21L, 1);
            answer.setAnswerTime(LocalDateTime.of(2026, 1, 1, 8, 0).plusDays(i == 3 ? 1 : 0));
            records.add(answer);
            pages.add(bookSession(i, USER_ID, 41L, "SUBMITTED"));
        }
        installBook(pages, records, List.of(bookQuestion(21L, "SINGLE", "Java,Java,图论", "遍历")));
        assertEquals(Map.of("Java", 120L, "图论", 120L), knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null)));
        verifyNoInteractions(answers, sessions, questions, questionSets, materials);
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setSize(2L);
        var first = service.pageWrongQuestions(USER_ID, query);
        assertEquals(120L, first.getTotal());
        assertEquals(List.of(3L, 120L), first.getRecords().stream().map(item -> item.getAnswerId()).toList());
        verify(sessions).selectQuestionSnapshots(USER_ID, Set.of(3L, 120L));
        query.setCurrent(Long.MAX_VALUE);
        assertTrue(service.pageWrongQuestions(USER_ID, query).getRecords().isEmpty());
        verify(answers).selectList(any());
    }

    @Test
    void historicalSearchOnlyMatchesTheAnsweredQuestionsOwnStemAndLabels() {
        var session = submittedSession();
        var original = bookQuestion(21L, "SHORT", null, "Java 100%_原题");
        original.setQuestionSetId(91L);
        original.setAnswerAnalysis("只在解析里");
        var other = bookQuestion(22L, "SINGLE", "另一题", "未答题干");
        other.setQuestionSetId(91L);
        session.setQuestionSnapshotJson(PracticeQuestions.snapshot(List.of(original, other)));
        var answer = bookAnswer(1L, 31L, 21L, 1);
        answer.setQuestionTypeSnapshot("SHORT");
        answer.setScoreSnapshot(8);
        installBook(List.of(session), List.of(answer), List.of(bookQuestion(21L, "SINGLE", "现标签", "现题干")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setQuestionType("SHORT_ANSWER");
        query.setKnowledgePoint("未标注知识点");
        query.setKeyword("jaVa 100%_");
        assertEquals(1L, service.pageWrongQuestions(USER_ID, query).getTotal());
        for (var text : List.of("未答题干", "现题干", "现标签", "只在解析里", "ja%")) {
            query.setKeyword(text);
            assertEquals(0L, service.pageWrongQuestions(USER_ID, query).getTotal(), text);
        }
    }

    @Test
    void groupingPreservesCaseAndKeywordOnlySeesOwnedVisibleTitles() {
        var session = submittedSession();
        session.setSessionName("期末复习");
        installBook(List.of(session), List.of(bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1)),
                List.of(bookQuestion(21L, "SINGLE", "Java", "搜索"), bookQuestion(22L, "SINGLE", "java", "排序")));
        jdbc.update("INSERT INTO study_material (id,user_id,title) VALUES (41,7,'教材甲')");
        jdbc.update("INSERT INTO question_set (id,user_id,title) VALUES (91,7,'题集乙')");
        assertEquals(Map.of("Java", 1L, "java", 1L), knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null)));
        var query = new WrongQuestionPageQuery();
        query.setKnowledgePoint("Java");
        for (var keyword : List.of("复习", "JAva", "教材甲", "题集乙")) {
            query.setKeyword(keyword);
            var page = service.pageWrongQuestions(USER_ID, query);
            assertEquals(1L, page.getTotal(), keyword);
            assertEquals(21L, page.getRecords().get(0).getQuestionId());
            assertEquals("教材甲", page.getRecords().get(0).getMaterialTitle());
            assertEquals("题集乙", page.getRecords().get(0).getQuestionSetTitle());
        }
        jdbc.update("UPDATE study_material SET user_id=8");
        jdbc.update("UPDATE question_set SET deleted=1");
        for (var keyword : List.of("教材甲", "题集乙")) {
            query.setKeyword(keyword);
            assertEquals(0L, service.pageWrongQuestions(USER_ID, query).getTotal());
        }
    }

    @Test
    void historicalWrongAnswersKeepTheirOwnQuestionSnapshot() {
        PracticeSession session = submittedSession();
        QuestionItem original = bookQuestion(21L, "SINGLE", "原知识点", "原题面");
        original.setQuestionSetId(session.getQuestionSetId());
        original.setCorrectAnswer("A");
        session.setQuestionSnapshotJson(PracticeQuestions.snapshot(List.of(original)));
        installBook(List.of(session), List.of(bookAnswer(1L, 31L, 21L, 1)),
                List.of(bookQuestion(21L, "SINGLE", "改后知识点", "改后题面")));

        var wrong = service.pageWrongQuestions(USER_ID, new WrongQuestionPageQuery()).getRecords().get(0);
        assertEquals("原题面", wrong.getStemText());
        assertEquals("A", wrong.getCorrectAnswer());
        assertEquals("原知识点", wrong.getKnowledgePoint());
    }

    @Test
    void oldWrongBookOnlyShowsKnownFullScores() {
        PracticeSession session = submittedSession();
        session.setTotalQuestions(2);
        session.setTotalScore(10);
        QuestionItem question = bookQuestion(21L, "SHORT", "算法", "搜索方法");
        question.setScore(2);
        PracticeAnswer answer = bookAnswer(1L, 31L, 21L, 1);
        answer.setObtainedScore(8);
        installBook(List.of(session), List.of(answer), List.of(question));

        var legacy = service.pageWrongQuestions(USER_ID, new WrongQuestionPageQuery()).getRecords().get(0);
        assertNull(legacy.getFullScore());
        assertEquals(8, legacy.getObtainedScore());
        jdbc.update("UPDATE practice_session SET total_questions=1 WHERE id=31");
        assertEquals(10, service.pageWrongQuestions(USER_ID, new WrongQuestionPageQuery()).getRecords().get(0).getFullScore());
    }

    @Test
    void wrongBookCarriesThePersistedPracticeSource() {
        PracticeSession session = submittedSession();
        session.setGenerationMode("MOCK");
        installBook(List.of(session), List.of(bookAnswer(1L, 31L, 21L, 1)),
                List.of(bookQuestion(21L, "SINGLE", "算法", "搜索方法")));

        var result = service.pageWrongQuestions(USER_ID, new WrongQuestionPageQuery());

        assertEquals("MOCK", result.getRecords().get(0).getGenerationMode());
    }

    @Test
    void knowledgeFilterMatchesCompleteLabelsRatherThanPrefixes() {
        installBook(List.of(submittedSession()), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1), bookAnswer(3L, 31L, 23L, 1)), List.of(
                bookQuestion(21L, "SINGLE", "算法", "搜索方法"),
                bookQuestion(22L, "SINGLE", "算法复杂度", "复杂度分析"),
                bookQuestion(23L, "SINGLE", "算法、时间复杂度", "排序方法")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setKnowledgePoint(" 算法 ");

        var result = service.pageWrongQuestions(USER_ID, query);

        assertEquals(2L, result.getTotal());
        assertEquals(List.of(23L, 21L), result.getRecords().stream().map(item -> item.getQuestionId()).toList());
        assertEquals(Map.of("算法", 2L, "算法复杂度", 1L, "时间复杂度", 1L),
                knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null)));
    }

    @Test
    void multipleLabelsAreSplitAndCountedOncePerWrongAnswerRecord() {
        installBook(List.of(submittedSession()), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 21L, 1), bookAnswer(3L, 31L, 22L, 1)), List.of(
                bookQuestion(21L, "SINGLE", " 算法,算法，图论、图论;动态规划；递归|搜索/排序\n查找\r\n算法", "题目"),
                bookQuestion(22L, "SINGLE", "算法", "题目")));

        Map<String, Long> counts = knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null));

        assertEquals(Map.of("算法", 3L, "图论", 2L, "动态规划", 2L, "递归", 2L, "搜索", 2L, "排序", 2L, "查找", 2L), counts);
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setKnowledgePoint("图论");
        assertEquals(2L, service.pageWrongQuestions(USER_ID, query).getTotal());
    }

    @Test
    void knowledgeCandidatesIncludeWrongQuestionsBeyondTheCurrentPage() {
        List<PracticeAnswer> storedAnswers = new ArrayList<>();
        List<QuestionItem> storedQuestions = new ArrayList<>();
        for (long index = 1; index <= 12; index++) {
            storedAnswers.add(bookAnswer(index, 31L, 20L + index, 1));
            storedQuestions.add(bookQuestion(20L + index, "SINGLE", "知识点" + index, "题目"));
        }
        installBook(List.of(submittedSession()), storedAnswers, storedQuestions);
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setSize(5L);

        var firstPage = service.pageWrongQuestions(USER_ID, query);
        Map<String, Long> counts = knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null));

        assertEquals(12L, firstPage.getTotal());
        assertEquals(3L, firstPage.getPages());
        assertEquals(5, firstPage.getRecords().size());
        assertEquals(12, counts.size());
        assertEquals(1L, counts.get("知识点1"));
        query.setCurrent(3L);
        assertEquals(List.of(22L, 21L), service.pageWrongQuestions(USER_ID, query).getRecords().stream()
                .map(item -> item.getQuestionId()).toList());
        assertEquals(counts, knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null)));
    }

    @Test
    void candidatesAndPagesExcludeForeignUnsubmittedRemovedAndMissingQuestions() {
        installBook(List.of(
                submittedSession(), bookSession(32L, 99L, 41L, "SUBMITTED"),
                bookSession(33L, USER_ID, 41L, "IN_PROGRESS")), List.of(
                bookAnswer(1L, 31L, 21L, 1),
                bookAnswer(2L, 32L, 22L, 1),
                bookAnswer(3L, 33L, 23L, 1),
                bookAnswer(4L, 31L, 24L, 0),
                bookAnswer(5L, 31L, 999L, 1)), List.of(
                bookQuestion(21L, "SINGLE", "可见知识点", "正常错题"),
                bookQuestion(22L, "SINGLE", "他人知识点", "不应可见"),
                bookQuestion(23L, "SINGLE", "未提交知识点", "不应可见"),
                bookQuestion(24L, "SINGLE", "已移出知识点", "不应可见")));

        assertEquals(Map.of("可见知识点", 1L), knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null)));
        var page = service.pageWrongQuestions(USER_ID, new WrongQuestionPageQuery());
        assertEquals(1L, page.getTotal());
        assertEquals(21L, page.getRecords().get(0).getQuestionId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"MULTIPLE", "MULTI", " multiple "})
    void materialAndMultipleTypeFiltersApplyEquallyToCandidatesAndPages(String type) {
        installBook(List.of(submittedSession(), bookSession(32L, USER_ID, 42L, "SUBMITTED")), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1),
                bookAnswer(3L, 31L, 23L, 1), bookAnswer(4L, 32L, 24L, 1)), List.of(
                bookQuestion(21L, "MULTIPLE", "多选知识点", "当前类型"),
                bookQuestion(22L, "MULTI", "历史多选知识点", "兼容类型"),
                bookQuestion(23L, "SINGLE", "单选知识点", "错误类型"),
                bookQuestion(24L, "MULTIPLE", "其他资料知识点", "错误资料")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setMaterialId(41L);
        query.setQuestionType(type);

        assertEquals(Map.of("多选知识点", 1L, "历史多选知识点", 1L),
                knowledgeCounts(service.listKnowledgePoints(USER_ID, 41L, type)));
        var page = service.pageWrongQuestions(USER_ID, query);
        assertEquals(List.of(22L, 21L), page.getRecords().stream().map(item -> item.getQuestionId()).toList());
        assertEquals(Map.of("其他资料知识点", 1L), knowledgeCounts(service.listKnowledgePoints(USER_ID, 42L, type)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SHORT_ANSWER", "SHORT", " short "})
    void historicalShortAnswerAliasWorksInBothDirections(String type) {
        installBook(List.of(submittedSession()), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1), bookAnswer(3L, 31L, 23L, 1)), List.of(
                bookQuestion(21L, "SHORT", "旧简答", "题目"),
                bookQuestion(22L, "SHORT_ANSWER", "新简答", "题目"),
                bookQuestion(23L, "JUDGE", "判断", "题目")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setQuestionType(type);

        assertEquals(Map.of("旧简答", 1L, "新简答", 1L), knowledgeCounts(service.listKnowledgePoints(USER_ID, null, type)));
        assertEquals(2L, service.pageWrongQuestions(USER_ID, query).getTotal());
    }

    @Test
    void knowledgeAndKeywordFiltersAreAppliedTogetherBeforePagination() {
        installBook(List.of(submittedSession()), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1), bookAnswer(3L, 31L, 23L, 1)), List.of(
                bookQuestion(21L, "SINGLE", "算法", "稳定排序方法"),
                bookQuestion(22L, "SINGLE", "算法", "图的深度搜索"),
                bookQuestion(23L, "SINGLE", "算法复杂度", "排序的时间开销")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setKnowledgePoint("算法");
        query.setKeyword(" 排序 ");
        query.setSize(1L);

        var page = service.pageWrongQuestions(USER_ID, query);

        assertEquals(1L, page.getTotal());
        assertEquals(21L, page.getRecords().get(0).getQuestionId());
        query.setKeyword("不匹配");
        assertEquals(0L, service.pageWrongQuestions(USER_ID, query).getTotal());
        assertEquals(Map.of("算法", 2L, "算法复杂度", 1L), knowledgeCounts(service.listKnowledgePoints(USER_ID, null, null)));
    }

    @Test
    void wrongQuestionAnalysisCountsOnlyMatchingQuestionsAcrossPages() {
        installBook(List.of(submittedSession(), bookSession(32L, USER_ID, 42L, "SUBMITTED")), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1), bookAnswer(3L, 31L, 23L, 1),
                bookAnswer(4L, 31L, 24L, 1), bookAnswer(5L, 32L, 25L, 1), bookAnswer(6L, 31L, 26L, 1)), List.of(
                bookQuestion(21L, "SINGLE", "递归、遍历、递归", "二叉树先序遍历"),
                bookQuestion(22L, "SINGLE", "递归", "二叉树的深度"),
                bookQuestion(23L, "SINGLE", null, "二叉树定义"),
                bookQuestion(24L, "SINGLE", "哈希冲突", "散列表查找"),
                bookQuestion(25L, "SINGLE", "其他资料", "二叉树"),
                bookQuestion(26L, "JUDGE", "其他题型", "二叉树")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setMaterialId(41L);
        query.setQuestionType("SINGLE");
        query.setKeyword("二叉树");
        query.setSize(1L);

        var result = service.analyzeWrongQuestions(USER_ID, query);

        assertEquals(3L, result.page().getTotal());
        assertEquals(3L, result.page().getPages());
        assertEquals(23L, result.page().getRecords().get(0).getQuestionId());
        assertEquals(Map.of("递归", 2L, "遍历", 1L), knowledgeCounts(result.knowledgePoints()));
        verify(sessions).selectList(any());
        verify(answers).selectList(any());
        query.setKeyword("不存在的主题");
        var empty = service.analyzeWrongQuestions(USER_ID, query);
        assertEquals(0L, empty.page().getTotal());
        assertTrue(empty.knowledgePoints().isEmpty());
    }

    @Test
    void blankAndSeparatorOnlyLabelsShareAnExplicitUnlabeledFilter() {
        installBook(List.of(submittedSession()), List.of(
                bookAnswer(1L, 31L, 21L, 1), bookAnswer(2L, 31L, 22L, 1),
                bookAnswer(3L, 31L, 23L, 1), bookAnswer(4L, 31L, 24L, 1)), List.of(
                bookQuestion(21L, "SINGLE", null, "题目"), bookQuestion(22L, "SINGLE", "  ", "题目"),
                bookQuestion(23L, "SINGLE", " ,，、;；|/\r\n ", "题目"), bookQuestion(24L, "SINGLE", "算法", "题目")));
        WrongQuestionPageQuery query = new WrongQuestionPageQuery();
        query.setKnowledgePoint("未标注知识点");

        assertEquals(Map.of("未标注知识点", 3L, "算法", 1L), knowledgeCounts(service.listKnowledgePoints(USER_ID, null, " ")));
        assertEquals(3L, service.pageWrongQuestions(USER_ID, query).getTotal());
        query.setKnowledgePoint(" ");
        query.setKeyword(" ");
        assertEquals(4L, service.pageWrongQuestions(USER_ID, query).getTotal());
    }

    @Test
    void noOwnedSubmittedSessionsMeansNoCandidatesOrDetailLookup() {
        installBook(List.of(bookSession(32L, 99L, 41L, "SUBMITTED")), List.of(), List.of());

        assertEquals(List.of(), service.listKnowledgePoints(USER_ID, null, null));
        assertEquals(0L, service.pageWrongQuestions(USER_ID, new WrongQuestionPageQuery()).getTotal());

        verifyNoInteractions(answers, questions, questionSets, materials);
    }

    private Map<String, Long> knowledgeCounts(List<WrongQuestionKnowledgePointVO> points) {
        return points.stream().collect(Collectors.toMap(WrongQuestionKnowledgePointVO::knowledgePoint,
                WrongQuestionKnowledgePointVO::wrongCount));
    }

    private PracticeSession bookSession(long id, long user, long materialId, String status) {
        PracticeSession session = submittedSession();
        session.setId(id);
        session.setUserId(user);
        session.setMaterialId(materialId);
        session.setSessionStatus(status);
        return session;
    }

    private PracticeAnswer bookAnswer(long id, long sessionId, long questionId, int markedWrong) {
        PracticeAnswer answer = wrongAnswer();
        answer.setId(id);
        answer.setSessionId(sessionId);
        answer.setQuestionId(questionId);
        answer.setMarkedWrong(markedWrong);
        return answer;
    }

    private QuestionItem bookQuestion(long id, String type, String knowledgePoint, String stem) {
        QuestionItem question = new QuestionItem();
        question.setId(id);
        question.setQuestionType(type);
        question.setKnowledgePoint(knowledgePoint);
        question.setStemText(stem);
        return question;
    }

    private PracticeAnswer wrongAnswer() {
        PracticeAnswer answer = new PracticeAnswer();
        answer.setId(11L);
        answer.setSessionId(31L);
        answer.setQuestionId(21L);
        answer.setMarkedWrong(1);
        answer.setUserAnswer("B");
        return answer;
    }

    private PracticeSession submittedSession() {
        PracticeSession session = new PracticeSession();
        session.setId(31L);
        session.setUserId(USER_ID);
        session.setQuestionSetId(91L);
        session.setMaterialId(41L);
        session.setSessionStatus("SUBMITTED");
        return session;
    }
}
