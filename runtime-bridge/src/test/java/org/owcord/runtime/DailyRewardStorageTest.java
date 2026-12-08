package org.owcord.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class DailyRewardStorageTest {
    @TempDir Path root;

    @Test void sqliteIsDefaultAndSurvivesReopening() throws Exception {
        Map<String,String> env = Map.of("OWCORD_DATA_DIR", root.toString());
        contract(env);
        assertTrue(Files.isRegularFile(root.resolve("daily-rewards.db")));
    }

    @Test void existingJsonIsPreserved() throws Exception {
        Map<String,String> env = Map.of("OWCORD_DATA_DIR", root.toString(), "OWCORD_STORAGE", "json");
        contract(env);
        assertTrue(Files.isDirectory(root.resolve("claims")));
        try (var storage = DailyRewardStorageFactory.open(Map.of("OWCORD_DATA_DIR", root.toString()))) {
            assertInstanceOf(JsonDailyRewardStorage.class, storage);
        }
    }

    @Test void refusesAmbiguousDefaultStorage() throws Exception {
        Files.createDirectories(root.resolve("claims"));
        Files.createFile(root.resolve("daily-rewards.db"));
        assertThrows(IllegalStateException.class, () -> DailyRewardStorageFactory.open(
            Map.of("OWCORD_DATA_DIR", root.toString())));
    }

    @Test void invalidConfigurationFailsWithoutFallback() {
        assertThrows(IllegalArgumentException.class, () -> DailyRewardStorageFactory.open(Map.of("OWCORD_STORAGE", "unknown")));
        assertThrows(IllegalArgumentException.class, () -> DailyRewardStorageFactory.open(Map.of("OWCORD_STORAGE", "postgresql")));
        assertThrows(IllegalArgumentException.class, () -> DailyRewardStorageFactory.open(Map.of("OWCORD_STORAGE", "mysql", "OWCORD_STORAGE_JDBC_URL", "jdbc:postgresql://localhost/test")));
    }

    @Test void externalProvidersWhenConfigured() throws Exception {
        String kind = System.getenv("OWCORD_STORAGE_INTEGRATION");
        org.junit.jupiter.api.Assumptions.assumeTrue(kind != null && !kind.isBlank());
        Map<String,String> env = new HashMap<>(System.getenv());
        env.put("OWCORD_STORAGE", kind);
        contract(env);
    }

    @Test void limitedStockCountsOldClaimsAndSerializesConcurrentWinners() throws Exception {
        Map<String,String> env=Map.of("OWCORD_DATA_DIR",root.toString(),"OWCORD_STORAGE","sqlite");
        Clock clock=Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"),ZoneOffset.UTC);
        try(var first=DailyRewardStorageFactory.open(env);var second=DailyRewardStorageFactory.open(env)) {
            DailyRewards a=new DailyRewards(first,clock), b=new DailyRewards(second,clock);
            assertTrue(a.supportsLimitedStock());
            assertEquals("claimed",a.claim("123","1","christmas","UTC","2026-12-01","2026-12-24","Server").get("status"));
            ExecutorService pool=Executors.newFixedThreadPool(8);
            try {
                List<Callable<Map<String,Object>>> tasks=new ArrayList<>();
                for(int i=2;i<=20;i++){
                    String user=Integer.toString(i);
                    DailyRewards api=i%2==0?a:b;
                    tasks.add(()->api.claimLimited("123",user,"christmas","UTC","2026-12-01","2026-12-24","Server",3));
                }
                List<Map<String,Object>> results=new ArrayList<>();
                for(var future:pool.invokeAll(tasks))results.add(future.get());
                assertEquals(2,results.stream().filter(v->v.get("status").equals("claimed")).count());
                assertEquals(17,results.stream().filter(v->v.get("status").equals("exhausted")).count());
            }finally{pool.shutdownNow();}
            assertEquals("duplicate",a.claimLimited("123","1","christmas","UTC","2026-12-01","2026-12-24","Server",3).get("status"));
            assertEquals("claimed",a.claimLimited("123","100","christmas","UTC","2026-12-01","2026-12-24","Other",1).get("status"));
            assertEquals("claimed",a.claimLimited("999","1","christmas","UTC","2026-12-01","2026-12-24","Server",3).get("status"));
        }
        try(var reopened=DailyRewardStorageFactory.open(env)){
            DailyRewards a=new DailyRewards(reopened,Clock.offset(clock,Duration.ofDays(1)));
            assertEquals("exhausted",a.claimLimited("123","99","christmas","UTC","2026-12-01","2026-12-24","Server",3).get("status"));
            assertEquals("claimed",a.claim("123","99","christmas","UTC","2026-12-01","2026-12-24","Fallback").get("status"));
        }
    }

    @Test void deadlineSettlementIsAtomicAndIncludesExistingStock() throws Exception {
        Map<String,String> env=Map.of("OWCORD_DATA_DIR",root.toString(),"OWCORD_STORAGE","sqlite");
        Clock first=Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"),ZoneOffset.UTC);
        Clock cutoff=Clock.fixed(Instant.parse("2026-12-12T22:59:59Z"),ZoneOffset.UTC);
        Clock after=Clock.fixed(Instant.parse("2026-12-12T23:00:00Z"),ZoneOffset.UTC);
        try(var store=DailyRewardStorageFactory.open(env);var second=DailyRewardStorageFactory.open(env)) {
            DailyRewards a=new DailyRewards(store,first);
            a.claim("123","1","christmas","Europe/Paris","2026-12-01","2026-12-31","Prize");
            a.claim("123","2","christmas","Europe/Paris","2026-12-01","2026-12-31","Other");
            a.claim("999","3","christmas","Europe/Paris","2026-12-01","2026-12-31","Other");
            assertEquals("not_due",new DailyRewards(store,cutoff).settleLimited("123","christmas","Europe/Paris","2026-12-12","Prize",2).get("status"));
            DailyRewards b=new DailyRewards(store,after), c=new DailyRewards(second,after);
            b.claim("123","4","christmas","Europe/Paris","2026-12-01","2026-12-31","Other");
            ExecutorService pool=Executors.newFixedThreadPool(8);
            try {
                List<Callable<Map<String,Object>>> tasks=new ArrayList<>();
                for(int i=0;i<20;i++){
                    DailyRewards api=i%2==0?b:c;
                    tasks.add(()->api.settleLimited("123","christmas","Europe/Paris","2026-12-12","Prize",2));
                }
                List<Map<String,Object>> results=new ArrayList<>();
                for(var future:pool.invokeAll(tasks))results.add(future.get());
                assertEquals(1,results.stream().filter(v->"awarded".equals(v.get("status"))).count());
                assertEquals("2",results.stream().filter(v->"awarded".equals(v.get("status"))).findFirst().orElseThrow().get("user_id"));
            }finally{pool.shutdownNow();}
            assertEquals("missing",b.lookup("123","2","christmas","2026-12-12").get("status"));
            var history=b.history("123","2","christmas","2026-12-01","2026-12-12");
            assertEquals(2,history.size());
            assertEquals(Boolean.TRUE,history.get(1).get("bonus"));
            assertEquals("exhausted",b.claimLimited("123","5","christmas","Europe/Paris","2026-12-01","2026-12-31","Prize",2).get("status"));
            assertEquals("none",b.settleLimited("111","christmas","Europe/Paris","2026-12-12","Prize",2).get("status"));
        }
        try(var reopened=DailyRewardStorageFactory.open(env)) {
            assertEquals("none",new DailyRewards(reopened,after).settleLimited("123","christmas","Europe/Paris","2026-12-12","Prize",2).get("status"));
        }
    }

    private void contract(Map<String,String> env) throws Exception {
        String campaign = "test-" + UUID.randomUUID();
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);
        try (var first = DailyRewardStorageFactory.open(env);
             var second = DailyRewardStorageFactory.open(env)) {
            DailyRewards a = new DailyRewards(first, clock), b = new DailyRewards(second, clock);
            ExecutorService pool = Executors.newFixedThreadPool(8);
            try {
                List<Callable<Map<String,Object>>> tasks = new ArrayList<>();
                for (int i = 0; i < 24; i++) {
                    DailyRewards api = i % 2 == 0 ? a : b;
                    String reward = "gift-" + i;
                    tasks.add(() -> api.claim("123", "456", campaign, "UTC", "2026-12-01", "2026-12-24", reward));
                }
                List<Map<String,Object>> results = new ArrayList<>();
                for (var future : pool.invokeAll(tasks)) results.add(future.get());
                assertEquals(1, results.stream().filter(r -> r.get("status").equals("claimed")).count());
                assertEquals(1, results.stream().map(r -> r.get("reward")).distinct().count());
            } finally { pool.shutdownNow(); }
            assertEquals("due", a.due("123", campaign, "UTC", "2026-12-01", "2026-12-24", "00:00").get("status"));
            assertEquals("already_reserved", b.due("123", campaign, "UTC", "2026-12-01", "2026-12-24", "00:00").get("status"));
        }
        try (var reopened = DailyRewardStorageFactory.open(env)) {
            DailyRewards api = new DailyRewards(reopened, clock);
            assertEquals("duplicate", api.claim("123", "456", campaign, "UTC", "2026-12-01", "2026-12-24", "another").get("status"));
            assertEquals("found", api.lookup("123", "456", campaign, "2026-12-01").get("status"));
            assertEquals("missing", api.lookup("999", "456", campaign, "2026-12-01").get("status"));
            // JSON preserves filesystem path semantics; SQL/Mongo keys remain case-sensitive.
            String expectedCaseStatus = "claimed";
            if (reopened instanceof JsonDailyRewardStorage) {
                Path probe = Files.createTempDirectory(root, "case-probe-");
                try {
                    Files.createFile(probe.resolve("lowercase"));
                    if (Files.exists(probe.resolve("LOWERCASE"))) expectedCaseStatus = "duplicate";
                } finally {
                    Files.deleteIfExists(probe.resolve("lowercase"));
                    Files.deleteIfExists(probe);
                }
            }
            assertEquals(expectedCaseStatus, api.claim("123", "456", campaign.toUpperCase(Locale.ROOT), "UTC", "2026-12-01", "2026-12-24", "case-sensitive").get("status"));
            DailyRewards next = new DailyRewards(reopened, Clock.offset(clock, Duration.ofDays(1)));
            assertEquals("claimed", next.claim("123", "456", campaign, "UTC", "2026-12-01", "2026-12-24", "tomorrow").get("status"));
            var history = api.history("123", "456", campaign, "2026-12-01", "2026-12-24");
            assertEquals(2, history.size());
            assertEquals("2026-12-01", history.get(0).get("date"));
            assertEquals("2026-12-02", history.get(1).get("date"));
            assertEquals("already_reserved", api.due("123", campaign, "UTC", "2026-12-01", "2026-12-24", "00:00").get("status"));
        }
    }
}
