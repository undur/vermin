package vermin.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Performs a single build: checks out, then runs Maven. Every build starts
 * from a fresh, shallow clone.
 */
class BuildRun {

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern( "HH:mm:ss" );

	private final Project _project;
	private final Path _settingsFile;
	private final Path _workspace;
	private final Path _repository;

	private Process _process;
	private boolean _cancelled;

	BuildRun( final Project project, final Path settingsFile, final Path workspace, final Path repository ) {
		_project = project;
		_settingsFile = settingsFile;
		_workspace = workspace;
		_repository = repository;
	}

	interface CommitListener {
		void checkedOut( String commit ) throws IOException;
	}

	/**
	 * @return The build's result: SUCCESS, FAILURE or CANCELLED
	 */
	Build.Status run( final Path logFile, final CommitListener commitListener ) throws IOException, InterruptedException {
		try( PrintWriter log = new PrintWriter( Files.newBufferedWriter( logFile, StandardCharsets.UTF_8 ), true )) {
			try {
				return run( log, commitListener );
			}
			catch( final IOException e ) {
				// Something we couldn't even start, such as a Maven that isn't there, or settings we can't read. That's for the user to see
				line( log, "vermin: " + e.getMessage() );
				return status( false );
			}
		}
	}

	private Build.Status run( final PrintWriter log, final CommitListener commitListener ) throws IOException, InterruptedException {
		final Settings settings = Settings.load( _settingsFile );
		final Settings.JDK jdk = settings.jdkNamed( _project.jdk() );

		if( jdk == null || !jdk.exists() ) {
			line( log, "vermin: the JDK '%s' %s".formatted( _project.jdk(), jdk == null ? "isn't in the settings" : "isn't at " + jdk.home() ) );
			return status( false );
		}

		deleteRecursively( _workspace );
		Files.createDirectories( _workspace.getParent() );

		final List<String> clone = List.of( "git", "clone", "--depth", "1", "--single-branch", "--branch", _project.branch(), "--", _project.git(), _workspace.toString() );

		if( execute( clone, _workspace.getParent(), Map.of(), log, null ) != 0 ) {
			return status( false );
		}

		final List<String> commit = new ArrayList<>();

		if( execute( List.of( "git", "rev-parse", "HEAD" ), _workspace, Map.of(), log, commit ) != 0 || commit.size() != 1 ) {
			return status( false );
		}

		commitListener.checkedOut( commit.getFirst() );

		return status( execute( mavenCommand( settings ), _workspace, Map.of( "JAVA_HOME", jdk.home().toString() ), log, null ) == 0 );
	}

	private synchronized Build.Status status( final boolean success ) {
		if( _cancelled ) {
			return Build.Status.CANCELLED;
		}

		return success ? Build.Status.SUCCESS : Build.Status.FAILURE;
	}

	/**
	 * vermin installs into a local repository of its own, so it never replaces
	 * the snapshots a developer has installed in theirs. Artifacts are also
	 * looked up in the shared one, but never written to it.
	 */
	private List<String> mavenCommand( final Settings settings ) {
		final List<String> command = new ArrayList<>();
		command.add( settings.maven().toString() );
		command.addAll( List.of( "--batch-mode", "--no-transfer-progress", "-Dstyle.color=never" ) );
		command.add( "-Dmaven.repo.local=" + _repository );

		if( settings.sharedRepository() != null ) {
			command.add( "-Dmaven.repo.local.tail=" + settings.sharedRepository() );
		}

		command.addAll( List.of( "-f", _project.pom() ) );

		if( _project.launchJvm() != null ) {
			command.add( "-Dlaunch.jvm=" + _project.launchJvm() );
		}

		if( _project.buildEnv() != null ) {
			command.add( "-Dbuild.env=" + _project.buildEnv() );
		}

		command.addAll( Arguments.parse( _project.mavenArguments() ) );
		command.addAll( List.of( "clean", _project.goal().phase() ) );
		return command;
	}

	/**
	 * Runs the command, writing its output to the log
	 *
	 * @param lines Where to collect lines of output as well. Can be null
	 */
	private int execute( final List<String> command, final Path directory, final Map<String, String> environment, final PrintWriter log, final List<String> lines ) throws IOException, InterruptedException {
		line( log, "$ " + String.join( " ", command ) );

		final ProcessBuilder builder = new ProcessBuilder( command )
				.directory( directory.toFile() )
				.redirectInput( ProcessBuilder.Redirect.from( Path.of( "/dev/null" ).toFile() ) )
				.redirectErrorStream( true );

		// There's nobody around to answer questions
		builder.environment().put( "GIT_TERMINAL_PROMPT", "0" );
		builder.environment().putIfAbsent( "GIT_SSH_COMMAND", "ssh -o BatchMode=yes" );
		builder.environment().putAll( environment );

		final Process process;

		synchronized( this ) {
			if( _cancelled ) {
				return -1;
			}

			process = builder.start();
			_process = process;
		}

		try( BufferedReader reader = new BufferedReader( new InputStreamReader( process.getInputStream(), StandardCharsets.UTF_8 ) )) {
			String outputLine;

			while( (outputLine = reader.readLine()) != null ) {
				line( log, outputLine );

				if( lines != null ) {
					lines.add( outputLine );
				}
			}
		}
		catch( final IOException e ) {
			// Reading from a process that's been killed can fail. Anything else is a problem
			synchronized( this ) {
				if( !_cancelled ) {
					throw e;
				}
			}
		}

		return process.waitFor();
	}

	synchronized void cancel() {
		_cancelled = true;

		if( _process != null ) {
			// Maven is started by a script, and starts processes of its own. Those have to go as well
			_process.descendants().forEach( ProcessHandle::destroyForcibly );
			_process.destroyForcibly();
		}
	}

	private static void line( final PrintWriter log, final String string ) {
		log.println( LocalTime.now().format( TIME ) + "  " + string );
	}

	private static void deleteRecursively( final Path path ) throws IOException {
		if( !Files.exists( path, LinkOption.NOFOLLOW_LINKS ) ) {
			return;
		}

		final List<Path> paths;

		// Doesn't follow symbolic links
		try( Stream<Path> walk = Files.walk( path )) {
			paths = walk.sorted( Comparator.reverseOrder() ).toList();
		}

		for( final Path p : paths ) {
			Files.delete( p );
		}
	}
}
