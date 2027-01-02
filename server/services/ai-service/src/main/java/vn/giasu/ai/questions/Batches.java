package vn.giasu.ai.questions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.giasu.ai.control.AiAnswer;
import vn.giasu.ai.control.AiFailure;
import vn.giasu.ai.control.AiFailure.Kind;
import vn.giasu.common.web.ApiException;

/**
 * Runs the calls of one operation in small batches side by side, so one long or broken answer does not lose the rest. What is missing after
 * the first round, for whatever reason, is asked for once more in smaller batches.
 */
@Component
class Batches {
    /** ask: gets the longest time the call may take. take: what to do with the answer; the answers come one after another. */
    record Call<A extends AiAnswer>(Function<Duration, A> ask, Consumer<A> take) {}

    private static final int BATCH = 10;
    private static final int SMALLER_BATCH = 5;
    private static final int SIDE_BY_SIDE = 3;
    private static final Duration ONE_CALL = Duration.ofSeconds(100);

    private final Duration limit;
    private final Duration minRound;

    /** limit: the caller gives up after 180 seconds, so what is done must be on its way before that. minRound: less is not worth another round. */
    Batches(@Value("${ai.generate.limit:150s}") Duration limit, @Value("${ai.generate.min-round:20s}") Duration minRound) {
        this.limit = limit;
        this.minRound = minRound;
    }

    /** missing: the calls for everything still to be done, for batches of the given size. */
    <A extends AiAnswer> Run run(IntFunction<List<Call<A>>> missing) { return run(limit, missing); }

    /** atMost: for an operation that should not take as long as the others. */
    <A extends AiAnswer> Run run(Duration atMost, IntFunction<List<Call<A>>> missing) {
        Run run = new Run(System.nanoTime() + (atMost.compareTo(limit) < 0 ? atMost : limit).toNanos());
        run.round(missing.apply(BATCH));
        // Asking again helps after a broken or short answer, not when nobody answered.
        if (run.answered && !run.refused && run.left().compareTo(minRound) >= 0) run.round(missing.apply(SMALLER_BATCH));
        return run;
    }

    static <T> List<List<T>> split(List<T> all, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < all.size(); i += size) parts.add(all.subList(i, Math.min(i + size, all.size())));
        return parts;
    }

    static final class Run {
        private final long end;
        private boolean answered;
        private boolean refused;
        /** Set when AI was switched off half way. */
        private AiFailure off;

        private Run(long end) { this.end = end; }

        /** It did answer, though maybe nothing of use. */
        boolean answered() { return answered && !refused && off == null; }

        /** Why there is nothing at all. */
        ApiException failure(String outOfScope) {
            if (refused) return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", outOfScope);
            return (off != null ? off : new AiFailure(answered ? Kind.BAD_FORMAT : Kind.UNAVAILABLE, "Không có kết quả nào dùng được")).toApi();
        }

        private Duration left() { return Duration.ofNanos(end - System.nanoTime()); }

        /** Calls not back when the time is up are given up, the others are kept. */
        private <A extends AiAnswer> void round(List<Call<A>> calls) {
            if (calls.isEmpty()) return;
            List<Callable<A>> asks = calls.stream().map(c -> (Callable<A>) () -> c.ask().apply(left().compareTo(ONE_CALL) < 0 ? left() : ONE_CALL)).toList();
            try (var pool = Executors.newFixedThreadPool(SIDE_BY_SIDE)) {
                List<Future<A>> answers = pool.invokeAll(asks, left().toMillis(), TimeUnit.MILLISECONDS);
                for (int i = 0; i < calls.size(); i++) take(answers.get(i), calls.get(i).take());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private <A extends AiAnswer> void take(Future<A> f, Consumer<A> take) throws InterruptedException {
            try {
                A a = f.get();
                answered = true;
                if (a.refused()) refused = true;
                else take.accept(a);
            } catch (CancellationException e) {
                // out of time: this batch stays missing
            } catch (ExecutionException e) {
                if (!(e.getCause() instanceof AiFailure failure)) throw new IllegalStateException(e.getCause());
                if (failure.kind() == Kind.OFF) off = failure;
                answered |= failure.kind() == Kind.UNFINISHED || failure.kind() == Kind.BAD_FORMAT;
            }
        }
    }
}
