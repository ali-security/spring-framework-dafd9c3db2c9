/*
 * Copyright 2002-2017 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.web.reactive.resource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.http.server.reactive.test.MockServerHttpRequest;
import org.springframework.mock.web.test.server.MockServerWebExchange;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link CachingResourceResolver}.
 *
 * @author Rossen Stoyanchev
 */
public class CachingResourceResolverTests {

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

			
	private Cache cache;

	private CachingResourceResolver cachingResolver;

	private ResourceResolverChain chain;

	private List<Resource> locations;


	@Before
	public void setup() {

		this.cache = new ConcurrentMapCache("resourceCache");
		this.cachingResolver = new CachingResourceResolver(this.cache);

		List<ResourceResolver> resolvers = new ArrayList<>();
		resolvers.add(this.cachingResolver);
		resolvers.add(new PathResourceResolver());
		this.chain = new DefaultResourceResolverChain(resolvers);

		this.locations = new ArrayList<>();
		this.locations.add(new ClassPathResource("test/", getClass()));
	}


	@Test
	public void resolveResourceInternal() {
		String file = "bar.css";
		Resource expected = new ClassPathResource("test/" + file, getClass());
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(""));
		Resource actual = this.chain.resolveResource(exchange, file, this.locations).block(TIMEOUT);

		assertEquals(expected, actual);
	}

	@Test
	public void resolveResourceInternalFromCache() {

		Resource expected = Mockito.mock(Resource.class);
		this.cache.put(CachingResourceResolver.RESOLVED_RESOURCE_CACHE_KEY_PREFIX + "bar.css", expected);

		String file = "bar.css";
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(""));
		Resource actual = this.chain.resolveResource(exchange, file, this.locations).block(TIMEOUT);

		assertSame(expected, actual);
	}

	@Test
	public void resolveResourceInternalNoMatch() {
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(""));
		assertNull(this.chain.resolveResource(exchange, "invalid.css", this.locations).block(TIMEOUT));
	}

	@Test
	public void resolverUrlPath() {
		String expected = "/foo.css";
		String actual = this.chain.resolveUrlPath(expected, this.locations).block(TIMEOUT);

		assertEquals(expected, actual);
	}

	@Test
	public void resolverUrlPathFromCache() {
		String expected = "cached-imaginary.css";
		this.cache.put(CachingResourceResolver.RESOLVED_URL_PATH_CACHE_KEY_PREFIX + "imaginary.css", expected);
		String actual = this.chain.resolveUrlPath("imaginary.css", this.locations).block(TIMEOUT);

		assertEquals(expected, actual);
	}

	@Test
	public void resolverUrlPathNoMatch() {
		assertNull(this.chain.resolveUrlPath("invalid.css", this.locations).block(TIMEOUT));
	}

	@Test
	public void resolveResourceAcceptEncodingInCacheKey() {
		String file = "bar.css";
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file)
				.header("Accept-Encoding", "gzip"));

		Resource expected = this.chain.resolveResource(exchange, file, this.locations).block(TIMEOUT);
		String cacheKey = CachingResourceResolver.RESOLVED_RESOURCE_CACHE_KEY_PREFIX + file + "+encoding=gzip";

		assertEquals(expected, this.cache.get(cacheKey).get());
	}

	@Test
	public void resolveResourceNoAcceptEncodingInCacheKey() {
		String file = "bar.css";
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file));

		Resource expected = this.chain.resolveResource(exchange, file, this.locations).block(TIMEOUT);
		String cacheKey = CachingResourceResolver.RESOLVED_RESOURCE_CACHE_KEY_PREFIX + file;

		assertEquals(expected, this.cache.get(cacheKey).get());
	}

	@Test
	public void resolveResourceAcceptEncodingInCacheKeyIsParsed() {
		String file = "bar.css";

		for (String acceptEncoding : new String[] {"GZIP", "Gzip", "deflate, gzip;q=1.0", " br , gzip "}) {
			MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file)
					.header("Accept-Encoding", acceptEncoding));
			String cacheKey = this.cachingResolver.computeKey(exchange, file);

			assertTrue("Expected gzip in cache key for Accept-Encoding [" + acceptEncoding + "]: " + cacheKey,
					cacheKey.endsWith("+encoding=gzip"));
		}
	}

	@Test
	public void resolveResourceGzipSubstringNotInCacheKey() {
		String file = "bar.css";

		for (String acceptEncoding : new String[] {"xgzip", "gzipx", "x-gzip-compat", "deflate, notgzip;q=1.0"}) {
			MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file)
					.header("Accept-Encoding", acceptEncoding));
			String cacheKey = this.cachingResolver.computeKey(exchange, file);

			assertFalse("Expected no gzip in cache key for Accept-Encoding [" + acceptEncoding + "]: " + cacheKey,
					cacheKey.endsWith("+encoding=gzip"));
		}
	}

	@Test
	public void resolveResourceCacheKeyMatchesGzipResolution() {
		String file = "bar.css";

		for (String acceptEncoding : new String[] {"gzip", "GZIP", "deflate, gzip;q=1.0", "xgzip", "gzipx", ""}) {
			MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file)
					.header("Accept-Encoding", acceptEncoding));
			boolean gzipAccepted = GzipResourceResolver.parseAcceptEncoding(exchange).contains("gzip");
			String cacheKey = this.cachingResolver.computeKey(exchange, file);

			assertEquals("Cache key [" + cacheKey + "] disagrees with gzip resolution for Accept-Encoding [" +
					acceptEncoding + "]", gzipAccepted, cacheKey.endsWith("+encoding=gzip"));
		}
	}

	@Test
	public void resolveResourceMatchingEncoding() {
		Resource resource = Mockito.mock(Resource.class);
		Resource gzResource = Mockito.mock(Resource.class);
		this.cache.put(CachingResourceResolver.RESOLVED_RESOURCE_CACHE_KEY_PREFIX + "bar.css", resource);
		this.cache.put(CachingResourceResolver.RESOLVED_RESOURCE_CACHE_KEY_PREFIX + "bar.css+encoding=gzip", gzResource);

		String file = "bar.css";
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file));
		assertSame(resource, this.chain.resolveResource(exchange, file, this.locations).block(TIMEOUT));

		exchange = MockServerWebExchange.from(MockServerHttpRequest.get(file).header("Accept-Encoding", "gzip"));
		assertSame(gzResource, this.chain.resolveResource(exchange, file, this.locations).block(TIMEOUT));
	}

}
