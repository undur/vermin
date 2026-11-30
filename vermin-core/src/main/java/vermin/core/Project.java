package vermin.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Something vermin can build: one branch of one git repository, and how to
 * run Maven on it. The name is vermin's own and needn't match the name of the
 * build product, nor the name an application is deployed under.
 *
 * @param jdk The name of one of the JDKs in the settings
 * @param pom Path to the POM, relative to the repository's root
 * @param mavenArguments Additional arguments for Maven, or null
 * @param launchJvm vermilingua's launch.jvm: the java executable <em>on the application server</em>, or null
 * @param buildEnv vermilingua's build.env, or null
 */
public record Project( String name, String git, String branch, String jdk, String pom, Goal goal, String mavenArguments, String launchJvm, String buildEnv ) {

	public enum Goal {
		/** Build and install in vermin's local repository, for use by other projects */
		INSTALL( "install" ),

		/** Build an application bundle */
		PACKAGE( "package" );

		private final String _phase;

		Goal( final String phase ) {
			_phase = phase;
		}

		/** @return The Maven phase, which is also the goal's name in the project file */
		public String phase() {
			return _phase;
		}

		static Goal of( final String phase ) {
			for( final Goal goal : values() ) {
				if( goal.phase().equals( phase ) ) {
					return goal;
				}
			}

			return null;
		}
	}

	/** Names become file and directory names, so these rules are also a safety matter */
	private static final Pattern NAME = Pattern.compile( "[A-Za-z0-9][A-Za-z0-9._-]{0,63}" );

	private static final Pattern BRANCH = Pattern.compile( "[A-Za-z0-9_][A-Za-z0-9._/+@-]*" );

	private static final String VERMILINGUA = "vermilingua";

	private static final Set<String> KEYS = Set.of( "git", "branch", "jdk", "pom", "goal", "mavenArguments", VERMILINGUA );
	private static final Set<String> VERMILINGUA_KEYS = Set.of( "launchJvm", "buildEnv" );

	public Project {
		name = trimmed( name );
		git = trimmed( git );
		branch = trimmed( branch );
		jdk = trimmed( jdk );
		pom = trimmed( pom );
		mavenArguments = trimmed( mavenArguments );
		launchJvm = trimmed( launchJvm );
		buildEnv = trimmed( buildEnv );

		if( pom == null ) {
			pom = "pom.xml";
		}
	}

	public static boolean isValidName( final String name ) {
		return name != null && NAME.matcher( name ).matches();
	}

	/**
	 * @return What's wrong with the project, in words meant for the user. Empty if it's OK
	 */
	public List<String> problems() {
		final List<String> problems = new ArrayList<>();

		if( !isValidName( name ) ) {
			problems.add( "The name must start with a letter or a digit, and contain only letters, digits, dots, dashes and underscores (64 at most)" );
		}

		if( git == null ) {
			problems.add( "A git repository is required" );
		}
		else if( git.startsWith( "-" ) || git.contains( "::" ) ) {
			problems.add( "That doesn't look like the URL of a git repository" );
		}

		if( branch == null || !BRANCH.matcher( branch ).matches() ) {
			problems.add( "A valid branch name is required" );
		}

		if( jdk == null ) {
			problems.add( "A JDK is required" );
		}

		final Path pomPath = Path.of( pom ).normalize();

		if( pomPath.isAbsolute() || pomPath.startsWith( ".." ) ) {
			problems.add( "The path to the POM must be relative to the repository, and inside it" );
		}

		if( goal == null ) {
			problems.add( "A goal is required" );
		}

		try {
			Arguments.parse( mavenArguments );
		}
		catch( final IllegalArgumentException e ) {
			problems.add( "Maven arguments: " + e.getMessage() );
		}

		return problems;
	}

	String toTOML() {
		final Map<String, Object> vermilingua = new LinkedHashMap<>();
		vermilingua.put( "launchJvm", launchJvm );
		vermilingua.put( "buildEnv", buildEnv );

		final Map<String, Object> map = new LinkedHashMap<>();
		map.put( "git", git );
		map.put( "branch", branch );
		map.put( "jdk", jdk );
		map.put( "pom", pom );
		map.put( "goal", goal.phase() );
		map.put( "mavenArguments", mavenArguments );
		map.put( VERMILINGUA, vermilingua );

		return "# Maintained by vermin. Edit freely, but comments are lost when the project is saved in the UI\n\n" + Toml.format( map );
	}

	/**
	 * Keys we don't know are an error, rather than being ignored, since they'd
	 * disappear when the project gets saved
	 */
	static Project fromTOML( final String name, final String toml ) throws IOException {
		final Map<String, Object> map = Toml.parse( toml );
		checkKeys( map, KEYS );

		final Map<String, Object> vermilingua = table( map, VERMILINGUA );
		checkKeys( vermilingua, VERMILINGUA_KEYS );

		final String goalString = string( map, "goal" );
		final Goal goal = Goal.of( goalString );

		if( goal == null ) {
			throw new IOException( "Unknown goal '%s'".formatted( goalString ) );
		}

		final Project project = new Project(
				name,
				string( map, "git" ),
				string( map, "branch" ),
				string( map, "jdk" ),
				string( map, "pom" ),
				goal,
				string( map, "mavenArguments" ),
				string( vermilingua, "launchJvm" ),
				string( vermilingua, "buildEnv" ) );

		if( !project.problems().isEmpty() ) {
			throw new IOException( String.join( ". ", project.problems() ) );
		}

		return project;
	}

	private static void checkKeys( final Map<String, Object> map, final Set<String> known ) throws IOException {
		for( final String key : map.keySet() ) {
			if( !known.contains( key ) ) {
				throw new IOException( "Unknown key '%s'".formatted( key ) );
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> table( final Map<String, Object> map, final String key ) throws IOException {
		final Object value = map.get( key );

		if( value == null ) {
			return Map.of();
		}

		if( !(value instanceof Map) ) {
			throw new IOException( "'%s' must be a table".formatted( key ) );
		}

		return (Map<String, Object>)value;
	}

	private static String string( final Map<String, Object> map, final String key ) throws IOException {
		final Object value = map.get( key );

		if( value != null && !(value instanceof String) ) {
			throw new IOException( "'%s' must be a string".formatted( key ) );
		}

		return (String)value;
	}

	private static String trimmed( final String s ) {
		return s == null || s.isBlank() ? null : s.strip();
	}

	/** For sorting */
	String sortKey() {
		return name.toLowerCase( Locale.ROOT );
	}
}
