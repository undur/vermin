package vermin.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * vermin's own settings, from vermin.toml. Every setting has a default that
 * works on a developer's machine, so the file is optional.
 *
 * <pre>
 * maven = "/opt/maven/bin/mvn"
 *
 * # Read-only fallback for artifacts not found in vermin's own local repository. "" for none
 * sharedRepository = "/home/me/.m2/repository"
 *
 * [[jdks]]
 * name = "JDK 27"
 * home = "/opt/jdk-27"
 * </pre>
 */
public record Settings( Path maven, Path sharedRepository, List<JDK> jdks ) {

	public record JDK( String name, Path home ) {

		public boolean exists() {
			return Files.isExecutable( home.resolve( "bin/java" ) );
		}
	}

	private static final Set<String> KEYS = Set.of( "maven", "sharedRepository", "jdks" );

	static Settings load( final Path file ) throws IOException {
		final Map<String, Object> map = Files.exists( file ) ? Toml.parse( Files.readString( file, StandardCharsets.UTF_8 ) ) : Map.of();

		for( final String key : map.keySet() ) {
			if( !KEYS.contains( key ) ) {
				throw new IOException( "%s: unknown key '%s'".formatted( file, key ) );
			}
		}

		final String maven = string( map, "maven", file );
		final String sharedRepository = string( map, "sharedRepository", file );

		return new Settings(
				maven == null ? findMaven() : Path.of( maven ),
				sharedRepository == null ? defaultSharedRepository() : sharedRepository.isBlank() ? null : Path.of( sharedRepository ),
				map.containsKey( "jdks" ) ? jdks( map.get( "jdks" ), file ) : defaultJDKs() );
	}

	public JDK jdkNamed( final String name ) {
		return jdks.stream().filter( jdk -> jdk.name().equals( name ) ).findFirst().orElse( null );
	}

	private static List<JDK> jdks( final Object value, final Path file ) throws IOException {
		final List<JDK> jdks = new ArrayList<>();

		if( !(value instanceof final List<?> list) ) {
			throw new IOException( "%s: 'jdks' must be a list".formatted( file ) );
		}

		for( final Object element : list ) {
			if( !(element instanceof final Map<?, ?> m) || !(m.get( "name" ) instanceof final String name) || !(m.get( "home" ) instanceof final String home) ) {
				throw new IOException( "%s: each of 'jdks' must have a 'name' and a 'home'".formatted( file ) );
			}

			jdks.add( new JDK( name, Path.of( home ) ) );
		}

		return List.copyOf( jdks );
	}

	private static List<JDK> defaultJDKs() {
		return List.of( new JDK( "JDK " + Runtime.version().feature(), Path.of( System.getProperty( "java.home" ) ) ) );
	}

	private static Path defaultSharedRepository() {
		return Path.of( System.getProperty( "user.home" ), ".m2", "repository" );
	}

	/**
	 * @return The first mvn found on the PATH or in the usual places. An application launched by a GUI often has a very short PATH
	 */
	private static Path findMaven() {
		final List<String> directories = new ArrayList<>( List.of( System.getenv().getOrDefault( "PATH", "" ).split( File.pathSeparator ) ) );
		directories.addAll( List.of( "/opt/homebrew/bin", "/usr/local/bin", "/usr/bin" ) );

		return directories.stream()
				.filter( d -> !d.isBlank() )
				.map( d -> Path.of( d, "mvn" ) )
				.filter( Files::isExecutable )
				.findFirst()
				.orElse( Path.of( "mvn" ) );
	}

	private static String string( final Map<String, Object> map, final String key, final Path file ) throws IOException {
		final Object value = map.get( key );

		if( value != null && !(value instanceof String) ) {
			throw new IOException( "%s: '%s' must be a string".formatted( file, key ) );
		}

		return (String)value;
	}
}
