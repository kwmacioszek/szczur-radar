import re, pathlib
S = pathlib.Path(__file__).resolve().parent  # a folder holding SearchPart.java.txt and a copy of szczur-radar-api/
d = S / "szczur-radar-api/src/test/java/pl/szczurradar/api/measurement"
src = (d / "ReadCostProbe.java").read_text()
src = src.replace("class ReadCostProbe", "class SearchCostProbe").replace("ReadCostProbe.class", "SearchCostProbe.class")
# days configurable (today's size vs 200k)
src = src.replace("private static final int DAYS = 425;", "private static final int DAYS = Integer.getInteger(\"search.days\", 425);")

# realistic text: 20 % Reddit with titles, lengths bootstrapped from real samples, words from real texts
src = src.replace('''			String body = kind == Kind.PREFILTERED ? "#" + CHANNEL
					: words(4 + (int) (Math.pow(random.nextDouble(), 2) * 90));''',
'''			boolean reddit = random.nextDouble() < Double.parseDouble(System.getProperty("search.reddit", "0.11"));
			String title = reddit ? text(CORPUS_EN_TITLES, TITLE_LENGTHS[random.nextInt(TITLE_LENGTHS.length)]) : null;
			String body = kind == Kind.PREFILTERED ? "#" + CHANNEL
					: reddit ? text(CORPUS_EN, REDDIT_LENGTHS[random.nextInt(REDDIT_LENGTHS.length)])
							: text(CORPUS_PL, Math.max(1, (int) (WYKOP_LENGTHS[random.nextInt(WYKOP_LENGTHS.length)] * WYKOP_SCALE)));
			if (kind != Kind.PREFILTERED && random.nextDouble() < 0.005) {
				body = body + " " + new String[] { "Żabka", "ŻABKA", "żabka" }[random.nextInt(3)] + " rośnie";
			}
			Source source = reddit ? Source.REDDIT : Source.WYKOP;''')
src = src.replace('''OffsetDateTime.ofInstant(published, ZONE), List.of(CHANNEL), null, body), Context.NONE));''',
'''OffsetDateTime.ofInstant(published, ZONE), List.of(CHANNEL), title, body), Context.NONE));''')
src = src.replace('''row(raws, rawId, Source.WYKOP.value(), "gzip"''', '''row(raws, rawId, source.value(), "gzip"''')
src = src.replace('''row(posts, id, Source.WYKOP.value(), ItemType.POST.value(), Long.toString(number), published, null, body,''',
'''row(posts, id, source.value(), ItemType.POST.value(), Long.toString(number), published, title, body,''')
src = src.replace('''					Source.WYKOP.language().value());''', '''					source.language().value());''')
src = src.replace('''return body.length() <= 60 ? body : body.substring(0, body.lastIndexOf(' ', 60));''',
'''int space = body.length() <= 60 ? -1 : body.lastIndexOf(' ', 60);
			return body.length() <= 60 ? body : space > 0 ? body.substring(0, space) : body.substring(0, 60);''')
src = src.replace('''		private String words(int count) {''', '''		/** Runs of 4-14 consecutive words of the corpus until {@code length} characters. */
		private String text(String[] corpus, int length) {
			StringBuilder out = new StringBuilder();
			while (out.length() < length) {
				int at = random.nextInt(corpus.length);
				int run = 4 + random.nextInt(11);
				for (int i = 0; i < run && at + i < corpus.length && out.length() < length; i++) {
					out.append(out.isEmpty() ? "" : " ").append(corpus[at + i]);
				}
			}
			return out.toString();
		}

		private String words(int count) {''')

# String[] binding
src = src.replace('''					case Integer number -> statement.setInt(index, number);''',
'''					case Integer number -> statement.setInt(index, number);
					case String[] array -> statement.setArray(index, db.createArrayOf("text", array));''')

# replace measure()
start = src.index("	@Test\n	void measure()")
end = src.index("	// Routes: what the application sends")
end = src.rindex("	// -----", 0, end)
extra = (S / "SearchPart.java.txt").read_text()
src = src[:start] + extra + "\n" + src[end:]
(d / "SearchCostProbe.java").write_text(src)
