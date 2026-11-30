package vermin.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * vermin's engine, to be hosted by some application. Everything it keeps is
 * in one directory:
 *
 * <pre>
 * vermin.toml       settings, optional
 * projects/         a TOML file for each project
 * builds/           the history of builds, with their logs
 * workspaces/       checked out sources
 * repository/       vermin's local Maven repository
 * </pre>
 *
 * Builds are performed one at a time.
 */
public class Vermin {

	private static final Logger logger = LoggerFactory.getLogger( Vermin.class );

	private record Queued( Project project, Build build ) {}

	private final Path _home;
	private final ProjectStore _projects;
	private final BuildStore _builds;

	private final Deque<Queued> _queue = new ArrayDeque<>();
	private Queued _current;
	private BuildRun _currentRun;

	public Vermin( final Path home ) throws IOException {
		_home = home.toAbsolutePath().normalize();
		_projects = new ProjectStore( _home.resolve( "projects" ) );
		_builds = new BuildStore( _home.resolve( "builds" ) );
		_builds.markUnfinishedAsInterrupted();

		Thread.ofPlatform().name( "vermin-builder" ).daemon().start( this::work );
		Runtime.getRuntime().addShutdownHook( new Thread( this::cancelCurrent, "vermin-shutdown" ) );
	}

	public Path home() {
		return _home;
	}

	public ProjectStore projects() {
		return _projects;
	}

	public BuildStore builds() {
		return _builds;
	}

	/**
	 * @return The current settings. Read each time, so changes take effect without a restart
	 */
	public Settings settings() throws IOException {
		return Settings.load( settingsFile() );
	}

	private Path settingsFile() {
		return _home.resolve( "vermin.toml" );
	}

	/**
	 * Queues a build of the project. If one is waiting already, that one is returned
	 */
	public Build build( final Project project ) throws IOException {
		synchronized( _queue ) {
			for( final Queued queued : _queue ) {
				if( queued.project().name().equals( project.name() ) ) {
					return queued.build();
				}
			}

			final Build build = _builds.create( project );
			_queue.add( new Queued( project, build ) );
			_queue.notifyAll();
			return build;
		}
	}

	/**
	 * Cancels the build, whether it's running or waiting. Does nothing if it's neither
	 */
	public void cancel( final String project, final int number ) throws IOException {
		synchronized( _queue ) {
			for( final Queued queued : List.copyOf( _queue ) ) {
				if( isBuild( queued, project, number ) ) {
					_queue.remove( queued );
					_builds.save( queued.build().finished( Build.Status.CANCELLED ) );
					return;
				}
			}

			if( isBuild( _current, project, number ) ) {
				_currentRun.cancel();
			}
		}
	}

	private static boolean isBuild( final Queued queued, final String project, final int number ) {
		return queued != null && queued.build().project().equals( project ) && queued.build().number() == number;
	}

	private void cancelCurrent() {
		synchronized( _queue ) {
			if( _currentRun != null ) {
				_currentRun.cancel();
			}
		}
	}

	private void work() {
		while( true ) {
			final Queued next;
			final BuildRun run;

			try {
				synchronized( _queue ) {
					while( _queue.isEmpty() ) {
						_queue.wait();
					}

					// Must be in the same breath as leaving the queue, or a build being cancelled might be in neither place
					next = _queue.remove();
					run = new BuildRun( next.project(), settingsFile(), _home.resolve( "workspaces" ).resolve( next.project().name() ), _home.resolve( "repository" ) );
					_current = next;
					_currentRun = run;
				}
			}
			catch( final InterruptedException e ) {
				return;
			}

			Build build = next.build().running();

			try {
				_builds.save( build );

				final Build running = build;
				final Build[] checkedOut = { running };

				final Build.Status status = run.run( _builds.log( build.project(), build.number() ), commit -> {
					checkedOut[0] = running.withCommit( commit );
					_builds.save( checkedOut[0] );
				} );

				build = checkedOut[0].finished( status );
			}
			catch( final InterruptedException e ) {
				build = build.finished( Build.Status.INTERRUPTED );
				Thread.currentThread().interrupt();
			}
			catch( final Exception e ) {
				logger.error( "Build {} of {} failed unexpectedly", build.number(), build.project(), e );
				build = build.finished( Build.Status.FAILURE );
			}

			synchronized( _queue ) {
				_current = null;
				_currentRun = null;
			}

			try {
				_builds.save( build );
			}
			catch( final IOException e ) {
				logger.error( "Couldn't save the result of build {} of {}", build.number(), build.project(), e );
			}

			logger.info( "Build {} of {}: {}", build.number(), build.project(), build.status() );

			if( Thread.currentThread().isInterrupted() ) {
				return;
			}
		}
	}
}
