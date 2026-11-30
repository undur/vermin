package vermin.app;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import ng.appserver.NGActionResults;
import ng.appserver.NGApplication;
import ng.appserver.http.NGRequest;
import ng.appserver.http.NGResponse;
import ng.appserver.http.NGResponses;
import ng.plugins.Routes;
import vermin.app.components.VMBuildPage;
import vermin.app.components.VMEditProjectPage;
import vermin.app.components.VMProjectPage;
import vermin.app.components.VMProjectsPage;
import vermin.core.Build;
import vermin.core.ProjectStore;
import vermin.core.Vermin;

public class Application extends NGApplication {

	private static final int MAX_LOG_CHUNK = 256 * 1024;

	private static final Set<String> LOOPBACK_ADDRESSES = Set.of( "127.0.0.1", "::1", "[::1]", "0:0:0:0:0:0:0:1", "[0:0:0:0:0:0:0:1]" );
	private static final Set<String> LOCAL_HOSTS = Set.of( "localhost", "127.0.0.1", "[::1]" );

	private final Vermin _vermin;

	public static void main( String[] args ) {
		NGApplication.run( args, Application.class );
	}

	public Application() {
		final String home = System.getProperty( "vermin.home", System.getProperty( "user.home" ) + "/.vermin" );

		try {
			_vermin = new Vermin( Path.of( home ) );
		}
		catch( final IOException e ) {
			throw new UncheckedIOException( "Couldn't start vermin in " + home, e );
		}
	}

	public static Vermin vermin() {
		return ((Application)NGApplication.application())._vermin;
	}

	@Override
	public Routes routes() {
		return super.routes()
				.map( "/", VMProjectsPage.class )
				.map( "/new", VMEditProjectPage.class )
				.map( "/edit/*", this::editPage )
				.map( "/project/*", this::projectPage )
				.map( "/build/*", this::buildPage )
				.map( "/log/*", this::log );
	}

	/**
	 * Whoever can use vermin can run anything they like as the user it runs
	 * as, and there's no login yet. The adaptor listens on every network
	 * interface, so until vermin has authentication it's up to us to turn away
	 * everything that doesn't come from this machine. Checking the host name
	 * keeps out web pages that have their own name resolve to this machine.
	 *
	 * Note that behind a proxy on this machine, every request is local.
	 */
	@Override
	public NGResponse dispatchRequest( final NGRequest request ) {
		if( !isLocal( request ) ) {
			return NGResponses.of( 403, "vermin only answers requests from the machine it runs on" );
		}

		return super.dispatchRequest( request );
	}

	private static boolean isLocal( final NGRequest request ) {
		final String host = request.headerForKey( "host" );

		if( host == null || !LOOPBACK_ADDRESSES.contains( request.remoteAddress() ) ) {
			return false;
		}

		try {
			return LOCAL_HOSTS.contains( String.valueOf( URI.create( "http://" + host ).getHost() ).toLowerCase() );
		}
		catch( final IllegalArgumentException e ) {
			return false;
		}
	}

	private NGActionResults projectPage( final NGRequest request ) {
		final ProjectStore.Stored stored = storedProject( request );

		if( stored == null ) {
			return notFound();
		}

		final VMProjectPage page = pageWithName( VMProjectPage.class, request.context() );
		page.project = stored.project();
		return page;
	}

	private NGActionResults editPage( final NGRequest request ) {
		final ProjectStore.Stored stored = storedProject( request );

		if( stored == null ) {
			return notFound();
		}

		final VMEditProjectPage page = pageWithName( VMEditProjectPage.class, request.context() );
		page.edit( stored );
		return page;
	}

	private NGActionResults buildPage( final NGRequest request ) {
		final Build build = build( request );

		if( build == null ) {
			return notFound();
		}

		final VMBuildPage page = pageWithName( VMBuildPage.class, request.context() );
		page.build = build;
		return page;
	}

	/**
	 * The build's log from the given offset (in bytes). The page showing the
	 * log keeps asking for what comes next until the build has finished.
	 */
	private NGActionResults log( final NGRequest request ) {
		// The status must be read before the log, or we might call the log finished without its last lines
		final Build build = build( request );

		if( build == null ) {
			return notFound();
		}

		long offset = 0;

		try {
			final String value = request.formValueForKey( "offset" );
			offset = value == null ? 0 : Math.max( 0, Long.parseLong( value ) );
		}
		catch( final NumberFormatException e ) {
			return NGResponses.of( 400, "Invalid offset" );
		}

		byte[] bytes = {};

		final Path file = vermin().builds().log( build.project(), build.number() );

		if( Files.exists( file ) ) {
			try( FileChannel channel = FileChannel.open( file )) {
				if( offset < channel.size() ) {
					final ByteBuffer buffer = ByteBuffer.allocate( (int)Math.min( MAX_LOG_CHUNK, channel.size() - offset ) );
					channel.read( buffer, offset );
					bytes = new byte[buffer.position()];
					buffer.flip().get( bytes );
				}
			}
			catch( final IOException e ) {
				throw new UncheckedIOException( e );
			}
		}

		final NGResponse response = NGResponses.ok( bytes );
		response.setHeader( "content-type", "text/plain; charset=utf-8" );
		response.setHeader( "x-content-type-options", "nosniff" );
		response.setHeader( "cache-control", "no-store" );
		response.setHeader( "x-vermin-status", build.status().name() );
		return response;
	}

	private static ProjectStore.Stored storedProject( final NGRequest request ) {
		final String[] path = path( request );

		try {
			return path.length == 2 ? vermin().projects().load( path[1] ) : null;
		}
		catch( final IOException e ) {
			throw new UncheckedIOException( e );
		}
	}

	private static Build build( final NGRequest request ) {
		final String[] path = path( request );

		if( path.length != 3 || !path[2].matches( "[1-9][0-9]{0,8}" ) ) {
			return null;
		}

		try {
			return vermin().builds().build( path[1], Integer.parseInt( path[2] ) );
		}
		catch( final IOException e ) {
			throw new UncheckedIOException( e );
		}
	}

	/**
	 * @return The elements of the URL's path. /build/thing/3 is [build, thing, 3]
	 */
	private static String[] path( final NGRequest request ) {
		return request.uri().replaceFirst( "[?#].*", "" ).substring( 1 ).split( "/" );
	}

	private static NGActionResults notFound() {
		return NGResponses.of( 404, "Not found" );
	}

	public static NGActionResults redirect( final String url ) {
		final NGResponse response = NGResponses.of( 302, "" );
		response.setHeader( "location", url );
		return response;
	}
}
