package vermin.core;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One build of a project, at one moment. Immutable; each change of status
 * makes a new instance.
 *
 * @param commit The commit that was built. Null until it's been checked out
 * @param finished Null until finished
 */
public record Build( String project, int number, Status status, String branch, String jdk, String commit, Instant queued, Instant started, Instant finished ) {

	public enum Status {
		QUEUED,
		RUNNING,
		SUCCESS,
		FAILURE,
		CANCELLED,

		/** vermin stopped before the build finished */
		INTERRUPTED;

		public boolean isFinished() {
			return this != QUEUED && this != RUNNING;
		}
	}

	static Build queued( final Project project, final int number ) {
		return new Build( project.name(), number, Status.QUEUED, project.branch(), project.jdk(), null, Instant.now(), null, null );
	}

	Build running() {
		return new Build( project, number, Status.RUNNING, branch, jdk, commit, queued, Instant.now(), null );
	}

	Build withCommit( final String newCommit ) {
		return new Build( project, number, status, branch, jdk, newCommit, queued, started, finished );
	}

	Build finished( final Status newStatus ) {
		return new Build( project, number, newStatus, branch, jdk, commit, queued, started, Instant.now() );
	}

	/**
	 * @return How long the build took, or has taken so far. Null if it never started
	 */
	public Duration duration() {
		if( started == null ) {
			return null;
		}

		return Duration.between( started, finished == null ? Instant.now() : finished );
	}

	String toTOML() {
		final Map<String, Object> map = new LinkedHashMap<>();
		map.put( "status", status.name() );
		map.put( "branch", branch );
		map.put( "jdk", jdk );
		map.put( "commit", commit );
		map.put( "queued", toString( queued ) );
		map.put( "started", toString( started ) );
		map.put( "finished", toString( finished ) );
		return Toml.format( map );
	}

	static Build fromTOML( final String project, final int number, final Map<String, Object> map ) {
		return new Build(
				project,
				number,
				Status.valueOf( (String)map.get( "status" ) ),
				(String)map.get( "branch" ),
				(String)map.get( "jdk" ),
				(String)map.get( "commit" ),
				toInstant( map.get( "queued" ) ),
				toInstant( map.get( "started" ) ),
				toInstant( map.get( "finished" ) ) );
	}

	private static String toString( final Instant instant ) {
		return instant == null ? null : instant.toString();
	}

	private static Instant toInstant( final Object value ) {
		return value == null ? null : Instant.parse( (String)value );
	}
}
