package vermin.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The projects, one TOML file each. Nothing is cached: the files are the
 * truth, and may be edited at any time.
 */
public class ProjectStore {

	private static final String SUFFIX = ".toml";

	/**
	 * A project as it was in its file
	 *
	 * @param source The file's content, for noticing that it's been changed by someone else
	 */
	public record Stored( Project project, String source ) {}

	/**
	 * A project file we can't use
	 */
	public record Broken( String name, String reason ) {}

	public record Listing( List<Project> projects, List<Broken> broken ) {}

	/**
	 * Thrown when the file isn't what it was when the user started editing it
	 */
	public static class ConflictException extends IOException {
		ConflictException( final String message ) {
			super( message );
		}
	}

	private final Path _directory;

	ProjectStore( final Path directory ) {
		_directory = directory;
	}

	public synchronized Listing list() throws IOException {
		final List<Project> projects = new ArrayList<>();
		final List<Broken> broken = new ArrayList<>();

		for( final String name : names() ) {
			try {
				projects.add( Project.fromTOML( name, Files.readString( file( name ), StandardCharsets.UTF_8 ) ) );
			}
			catch( final IOException e ) {
				broken.add( new Broken( name, e.getMessage() ) );
			}
		}

		projects.sort( Comparator.comparing( Project::sortKey ) );
		return new Listing( projects, broken );
	}

	/**
	 * @return The project, or null if there is none by that name
	 */
	public synchronized Stored load( final String name ) throws IOException {
		// Checking against the directory's listing, rather than for the file's existence, so that names are case sensitive on every file system
		if( !Project.isValidName( name ) || !names().contains( name ) ) {
			return null;
		}

		final String source = Files.readString( file( name ), StandardCharsets.UTF_8 );
		return new Stored( Project.fromTOML( name, source ), source );
	}

	/**
	 * @param expectedSource The content of the file when editing started. Null for a new project
	 */
	public synchronized void save( final Project project, final String expectedSource ) throws IOException {
		if( !project.problems().isEmpty() ) {
			throw new IllegalArgumentException( String.join( ". ", project.problems() ) );
		}

		final Path file = file( project.name() );

		if( expectedSource == null ) {
			if( Files.exists( file ) ) {
				throw new ConflictException( "There's already a project by that name" );
			}
		}
		else if( !Files.exists( file ) || !Files.readString( file, StandardCharsets.UTF_8 ).equals( expectedSource ) ) {
			throw new ConflictException( "The project's file was changed while you were editing. Open the project again to see the changes" );
		}

		Toml.writeAtomically( file, project.toTOML() );
	}

	private List<String> names() throws IOException {
		if( !Files.isDirectory( _directory ) ) {
			return List.of();
		}

		try( Stream<Path> files = Files.list( _directory )) {
			return files
					.filter( Files::isRegularFile )
					.map( f -> f.getFileName().toString() )
					.filter( f -> f.endsWith( SUFFIX ) )
					.map( f -> f.substring( 0, f.length() - SUFFIX.length() ) )
					.filter( Project::isValidName )
					.sorted()
					.toList();
		}
	}

	private Path file( final String name ) {
		return _directory.resolve( name + SUFFIX );
	}
}
