package vermin.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The history of builds: a directory for each, containing build.toml and log.txt
 */
public class BuildStore {

	private static final Logger logger = LoggerFactory.getLogger( BuildStore.class );

	private final Path _directory;

	BuildStore( final Path directory ) {
		_directory = directory;
	}

	/**
	 * @return The project's builds, the newest first
	 */
	public List<Build> builds( final String project ) throws IOException {
		final List<Build> builds = new ArrayList<>();

		for( final int number : numbers( project ) ) {
			final Build build = build( project, number );

			if( build != null ) {
				builds.add( build );
			}
		}

		builds.sort( Comparator.comparingInt( Build::number ).reversed() );
		return builds;
	}

	/**
	 * @return The project's newest build, or null
	 */
	public Build latest( final String project ) throws IOException {
		final List<Integer> numbers = numbers( project );
		return numbers.isEmpty() ? null : build( project, numbers.getLast() );
	}

	/**
	 * @return The build, or null if there's none (or it can't be read)
	 */
	public Build build( final String project, final int number ) throws IOException {
		if( !Project.isValidName( project ) ) {
			return null;
		}

		final Path file = directory( project, number ).resolve( "build.toml" );

		if( !Files.exists( file ) ) {
			return null;
		}

		try {
			return Build.fromTOML( project, number, Toml.parse( Files.readString( file, StandardCharsets.UTF_8 ) ) );
		}
		catch( final IOException | RuntimeException e ) {
			logger.warn( "Ignoring unreadable build {}", file, e );
			return null;
		}
	}

	public Path log( final String project, final int number ) {
		if( !Project.isValidName( project ) ) {
			throw new IllegalArgumentException( "Invalid project name" );
		}

		return directory( project, number ).resolve( "log.txt" );
	}

	synchronized Build create( final Project project ) throws IOException {
		final List<Integer> numbers = numbers( project.name() );
		final Build build = Build.queued( project, numbers.isEmpty() ? 1 : numbers.getLast() + 1 );
		save( build );
		return build;
	}

	void save( final Build build ) throws IOException {
		Toml.writeAtomically( directory( build.project(), build.number() ).resolve( "build.toml" ), build.toTOML() );
	}

	/**
	 * Finishes builds that were under way, or waiting, when vermin last stopped
	 */
	void markUnfinishedAsInterrupted() throws IOException {
		if( !Files.isDirectory( _directory ) ) {
			return;
		}

		final List<Path> projects;

		try( Stream<Path> s = Files.list( _directory )) {
			projects = s.filter( Files::isDirectory ).toList();
		}

		for( final Path project : projects ) {
			for( final Build build : builds( project.getFileName().toString() ) ) {
				if( !build.status().isFinished() ) {
					save( build.finished( Build.Status.INTERRUPTED ) );
				}
			}
		}
	}

	/**
	 * @return The numbers of the project's builds, in order
	 */
	private List<Integer> numbers( final String project ) throws IOException {
		if( !Project.isValidName( project ) || !Files.isDirectory( _directory.resolve( project ) ) ) {
			return List.of();
		}

		try( Stream<Path> s = Files.list( _directory.resolve( project ) )) {
			return s
					.map( p -> p.getFileName().toString() )
					.filter( n -> n.matches( "[1-9][0-9]{0,8}" ) )
					.map( Integer::valueOf )
					.sorted()
					.toList();
		}
	}

	private Path directory( final String project, final int number ) {
		return _directory.resolve( project ).resolve( String.valueOf( number ) );
	}
}
