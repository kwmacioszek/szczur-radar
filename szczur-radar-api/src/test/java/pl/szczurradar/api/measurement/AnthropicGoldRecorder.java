package pl.szczurradar.api.measurement;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.TextBlockParam;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.Assessor;
import pl.szczurradar.api.agents.assessor.contract.ContractJson;
import pl.szczurradar.api.llm.Channel;
import pl.szczurradar.api.llm.LlmClient;
import pl.szczurradar.api.llm.LlmRequest;
import pl.szczurradar.api.llm.LlmResponse;
import pl.szczurradar.api.llm.OutputMode;
import pl.szczurradar.api.llm.Provider;
import pl.szczurradar.api.llm.ServiceTier;
import pl.szczurradar.api.llm.transport.ProviderSchemas;
import pl.szczurradar.api.measurement.GoldLabels.Post;

/**
 * Records the gold set with a Claude model called directly at the Anthropic API (measurement only: the
 * application has no Anthropic provider). The recordings are labelled {@code openrouter} because the
 * provider set is production's; the model id tells them apart. Key from {@code ANTHROPIC_API_KEY}.
 *
 * <pre>
 * ./mvnw -Pmeasurement test -Dtest=AnthropicGoldRecorder -Danthropic.model=claude-haiku-5-5 \
 *     -Danthropic.config=anthropic-haiku-5.5 [-Dgold.limit=5]
 * </pre>
 */
@Tag("measurement")
class AnthropicGoldRecorder {

	@Test
	@SuppressWarnings("unchecked")
	void recordsTheGoldSet() throws IOException {
		String model = Objects.requireNonNull(System.getProperty("anthropic.model"), "anthropic.model");
		String config = Objects.requireNonNull(System.getProperty("anthropic.config"), "anthropic.config");
		int limit = Integer.getInteger("gold.limit", Integer.MAX_VALUE);
		Set<String> done = Recording.readAll(config)
			.stream()
			.filter(Recording::current)
			.map(Recording::postId)
			.collect(Collectors.toSet());
		List<Post> posts = GoldLabels.readPosts(GoldLabels.POSTS);
		AnthropicClient anthropic = AnthropicOkHttpClient.builder().fromEnv().maxRetries(6).build();
		LlmClient client = request -> call(anthropic, model, request);
		Assessor assessor = new Assessor(client, Provider.OPENROUTER, model, Clock.systemUTC());
		int recorded = 0;
		for (Post post : posts) {
			if (done.contains(post.postId()) || recorded >= limit) {
				continue;
			}
			AssessmentResult result = GoldRecorder.assess(assessor, post.input());
			Recording.of(post.postId(), config, Provider.OPENROUTER, result).write();
			recorded++;
			System.out.printf("%s %-6s %-26s %6d ms%n", post.postId(), result.status().value(),
					result.failureClass() == null ? "" : result.failureClass().value(),
					result.provenance().durationMs());
		}
		System.out.printf("recorded %d posts of %s%n", recorded, config);
	}

	@SuppressWarnings("unchecked")
	private static LlmResponse call(AnthropicClient anthropic, String model, LlmRequest request) {
		// The same schema subset as for strict mode: no count, length or uniqueness limits.
		Map<String, Object> schema = ContractJson.MAPPER
			.readValue(ProviderSchemas.forProvider(Provider.OPENROUTER, request.outputSchema()), Map.class);
		JsonOutputFormat.Schema.Builder format = JsonOutputFormat.Schema.builder();
		schema.forEach((key, value) -> format.putAdditionalProperty(key, JsonValue.from(value)));
		Message message = anthropic.messages()
			.create(MessageCreateParams.builder()
				.model(model)
				.maxTokens(LlmClient.MAX_OUTPUT_TOKENS)
				.systemOfTextBlockParams(List.of(TextBlockParam.builder()
					.text(request.systemPrompt())
					.cacheControl(CacheControlEphemeral.builder().build())
					.build()))
				.outputConfig(OutputConfig.builder()
					.format(JsonOutputFormat.builder().schema(format.build()).build())
					.build())
				.addUserMessage(request.userMessage())
				.build());
		String text = message.content()
			.stream()
			.flatMap(block -> block.text().stream())
			.map(block -> block.text())
			.collect(Collectors.joining());
		long read = message.usage().cacheReadInputTokens().orElse(0L);
		long input = message.usage().inputTokens() + read + message.usage().cacheCreationInputTokens().orElse(0L);
		return new LlmResponse(text, Provider.OPENROUTER, model, Channel.OPENROUTER, ServiceTier.DEFAULT, false, null,
				OutputMode.JSON_SCHEMA, (int) input, (int) message.usage().outputTokens(), (int) read, 1);
	}

}
